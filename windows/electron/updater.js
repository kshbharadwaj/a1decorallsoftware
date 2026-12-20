// Auto-update supporting single .exe OR split zip parts
// (A1-Gifts-Decor-Admin.zip.part00/01/02...) on GitHub Release.
const fs = require('fs');
const https = require('https');
const http = require('http');
const crypto = require('crypto');
const zlib = require('zlib');
const path = require('path');
const os = require('os');

function httpsGet(url, headers, version, redirects = 0) {
  return new Promise((resolve, reject) => {
    if (redirects > 5) return reject(new Error('Too many redirects from the update server.'));
    const isHttps = url.startsWith('https://');
    const isLocalHttp = url.startsWith('http://127.0.0.1') || url.startsWith('http://localhost');
    if (!isHttps && !isLocalHttp) return reject(new Error('Update server sent an insecure redirect.'));
    const lib = isHttps ? https : http;
    const req = lib.get(url, { headers: { 'User-Agent': `A1DecorationAdmin/${version} (Windows)`, ...headers } }, (res) => {
      if ([301, 302, 303, 307, 308].includes(res.statusCode)) {
        res.resume();
        const loc = res.headers.location;
        if (!loc) return reject(new Error('Update server sent an empty redirect.'));
        return resolve(httpsGet(new URL(loc, url).toString(), headers, version, redirects + 1));
      }
      if (res.statusCode !== 200) {
        res.resume();
        return reject(new Error(`Update server replied with error ${res.statusCode}. Please try again later.`));
      }
      resolve(res);
    });
    req.setTimeout(60000, () => req.destroy(new Error('Network timed out. Check your internet connection.')));
    req.on('error', reject);
  });
}

const PART_RE = /\.zip\.part(\d+)$/i;
function selectUpdateAssets(assets) {
  assets = assets || [];
  const parts = assets
    .filter((a) => PART_RE.test(a.name))
    .sort((a, b) => Number(a.name.match(PART_RE)[1]) - Number(b.name.match(PART_RE)[1]));
  if (parts.length) {
    // Parts must be contiguous from 00.
    for (let i = 0; i < parts.length; i++) {
      if (Number(parts[i].name.match(PART_RE)[1]) !== i) return null;
    }
    return { kind: 'parts', assets: parts };
  }
  const exe = assets.find((a) => /\.exe$/i.test(a.name));
  if (exe) return { kind: 'exe', assets: [exe] };
  return null;
}

async function checkForUpdate({ apiUrl, version, buildDateUtc, ownSize }) {
  const res = await httpsGet(apiUrl, { Accept: 'application/vnd.github+json' }, version);
  const chunks = [];
  for await (const c of res) chunks.push(c);
  const data = JSON.parse(Buffer.concat(chunks).toString('utf8'));
  const sel = selectUpdateAssets(data.assets);
  if (!sel) throw new Error('The Windows app update file was not found on the server.');
  const newest = sel.assets.map((a) => a.updated_at).sort().pop();
  const totalSize = sel.assets.reduce((s, a) => s + a.size, 0);
  const available = Date.parse(newest) > Date.parse(buildDateUtc)
    && !(sel.kind === 'exe' && sel.assets[0].size === ownSize);
  return {
    available,
    kind: sel.kind,
    releaseName: data.name || '',
    assetUpdatedAt: newest,
    size: totalSize,
    currentVersion: version,
    assets: sel.assets.map((a) => ({
      name: a.name,
      size: a.size,
      downloadUrl: a.browser_download_url,
      sha256: (a.digest || '').startsWith('sha256:') ? a.digest.slice(7).toLowerCase() : '',
    })),
  };
}

async function downloadToFile(url, dest, version, onBytes) {
  const res = await httpsGet(url, { Accept: 'application/octet-stream' }, version);
  const hash = crypto.createHash('sha256');
  let received = 0;
  await new Promise((resolve, reject) => {
    const out = fs.createWriteStream(dest);
    res.on('data', (chunk) => { received += chunk.length; hash.update(chunk); if (onBytes) onBytes(chunk.length); });
    res.pipe(out);
    out.on('finish', resolve);
    out.on('error', reject);
    res.on('error', reject);
  });
  return { received, sha256: hash.digest('hex') };
}

// Minimal zip reader: find first .exe entry, inflate (method 8) or store (0).
function extractExeFromZip(zipPath, destPath) {
  const buf = fs.readFileSync(zipPath);
  // End of central directory record (search from end, comment <= 64k)
  let eocd = -1;
  for (let i = buf.length - 22; i >= Math.max(0, buf.length - 22 - 65536); i--) {
    if (buf.readUInt32LE(i) === 0x06054b50) { eocd = i; break; }
  }
  if (eocd < 0) throw new Error('Downloaded update archive is damaged.');
  const count = buf.readUInt16LE(eocd + 10);
  let off = buf.readUInt32LE(eocd + 16);
  for (let n = 0; n < count; n++) {
    if (buf.readUInt32LE(off) !== 0x02014b50) throw new Error('Downloaded update archive is damaged.');
    const method = buf.readUInt16LE(off + 10);
    const compSize = buf.readUInt32LE(off + 20);
    const nameLen = buf.readUInt16LE(off + 28);
    const extraLen = buf.readUInt16LE(off + 30);
    const commentLen = buf.readUInt16LE(off + 32);
    const localOff = buf.readUInt32LE(off + 42);
    const name = buf.toString('utf8', off + 46, off + 46 + nameLen);
    if (/\.exe$/i.test(name) && !name.endsWith('/')) {
      if (buf.readUInt32LE(localOff) !== 0x04034b50) throw new Error('Downloaded update archive is damaged.');
      const lNameLen = buf.readUInt16LE(localOff + 26);
      const lExtraLen = buf.readUInt16LE(localOff + 28);
      const dataStart = localOff + 30 + lNameLen + lExtraLen;
      const comp = buf.subarray(dataStart, dataStart + compSize);
      const data = method === 8 ? zlib.inflateRawSync(comp) : method === 0 ? Buffer.from(comp) : null;
      if (!data) throw new Error('Downloaded update archive uses an unsupported format.');
      fs.writeFileSync(destPath, data);
      return { name, size: data.length };
    }
    off += 46 + nameLen + extraLen + commentLen;
  }
  throw new Error('Downloaded update archive did not contain the app.');
}

function isPermissionError(e) {
  return e && ['EACCES','EPERM','EROFS','EBUSY'].includes(e.code);
}
function ensureWritableDir(dir) {
  fs.mkdirSync(dir, { recursive: true });
  const probe = path.join(dir, '.a1-write-test-' + process.pid);
  fs.writeFileSync(probe, 'ok');
  fs.unlinkSync(probe);
  return dir;
}
function pickWorkDir(preferred) {
  const candidates = [preferred, path.join(os.tmpdir(), 'A1GiftsDecorUpdate')].filter(Boolean);
  let last;
  for (const c of candidates) {
    try { return ensureWritableDir(c); } catch (e) { last = e; }
  }
  throw new Error('Could not create a writable folder for the update download. Free some disk space and try again.' + (last ? '' : ''));
}
function psQuote(v) { return "'" + String(v).replace(/'/g, "''") + "'"; }

// Windows: ask for admin rights (UAC) to replace an exe in a read-only
// folder such as Program Files. Resolves true only if the copy finished.
function elevatedReplace({ stagedPath, exePath, workDir, spawn }) {
  return new Promise((resolve) => {
    const oldPath = exePath + '.old';
    const doneFile = path.join(workDir, 'elevated-done.txt');
    try { fs.unlinkSync(doneFile); } catch (_) {}
    const helper = path.join(workDir, 'a1-update-helper.ps1');
    const script = [
      "$ErrorActionPreference = 'Stop'",
      `try { Remove-Item -LiteralPath ${psQuote(oldPath)} -Force -ErrorAction SilentlyContinue } catch {}`,
      `try { Rename-Item -LiteralPath ${psQuote(exePath)} -NewName ${psQuote(path.basename(oldPath))} -Force } catch {}`,
      `Copy-Item -LiteralPath ${psQuote(stagedPath)} -Destination ${psQuote(exePath)} -Force`,
      `Set-Content -LiteralPath ${psQuote(doneFile)} -Value 'ok'`,
    ].join('\r\n');
    try { fs.writeFileSync(helper, script); } catch (_) { return resolve(false); }
    const inner = `Start-Process powershell.exe -Verb RunAs -Wait -WindowStyle Hidden -ArgumentList @('-NoProfile','-ExecutionPolicy','Bypass','-File',${psQuote(helper)})`;
    let child;
    try {
      child = spawn('powershell.exe', ['-NoProfile', '-ExecutionPolicy', 'Bypass', '-Command', inner],
        { windowsHide: true, stdio: 'ignore' });
    } catch (_) { return resolve(false); }
    if (!child || typeof child.on !== 'function') return resolve(false);
    const timer = setTimeout(() => resolve(fs.existsSync(doneFile)), 120000);
    child.on('error', () => { clearTimeout(timer); resolve(false); });
    child.on('close', () => { clearTimeout(timer); resolve(fs.existsSync(doneFile)); });
  });
}

function createDesktopShortcut({ targetPath, workDir, spawn }) {
  // Best effort only; failure must never block the update.
  try {
    const helper = path.join(workDir, 'a1-shortcut.ps1');
    const script = [
      "$ws = New-Object -ComObject WScript.Shell",
      "$desktop = [Environment]::GetFolderPath('Desktop')",
      "$lnk = $ws.CreateShortcut((Join-Path $desktop 'A1 Gifts & Decor.lnk'))",
      `$lnk.TargetPath = ${psQuote(targetPath)}`,
      `$lnk.WorkingDirectory = ${psQuote(path.dirname(targetPath))}`,
      "$lnk.Save()",
    ].join('\r\n');
    fs.writeFileSync(helper, script);
    const child = spawn('powershell.exe',
      ['-NoProfile', '-ExecutionPolicy', 'Bypass', '-File', helper],
      { windowsHide: true, stdio: 'ignore', detached: true });
    if (child && child.unref) child.unref();
  } catch (_) {}
}

async function downloadAndInstall(info, opts) {
  const { exePath, version, onProgress, onStatus, spawn, quit } = opts;
  if (!exePath) throw new Error('Auto-update works in the portable Windows EXE build.');
  // Download into a writable folder (userData/temp), NEVER beside the exe:
  // the exe may live in Program Files or another read-only folder.
  const workDir = pickWorkDir(opts.workDir);
  const stagedPath = path.join(workDir, 'A1-Decoration-Admin.exe.new');
  const tmpZip = path.join(workDir, 'a1-update.zip');
  const partPaths = [];
  let done = 0;
  const total = info.size || info.assets.reduce((s, a) => s + a.size, 0);
  const tick = (n) => { done += n; if (onProgress && total > 0) onProgress(Math.min(100, Math.round(done * 100 / total))); };
  const cleanupDownloads = () => {
    for (const p of [...partPaths, tmpZip]) { try { fs.unlinkSync(p); } catch (_) {} }
  };
  try {
    if (info.kind === 'parts') {
      for (const a of info.assets) {
        const p = path.join(workDir, 'a1-update-' + a.name);
        partPaths.push(p);
        const r = await downloadToFile(a.downloadUrl, p, version, tick);
        if (r.received !== a.size) throw new Error('The downloaded update was incomplete, so it was not installed. Please try again.');
        if (a.sha256 && r.sha256 !== a.sha256) throw new Error('The downloaded update failed its safety check, so it was not installed. Please try again.');
      }
      const out = fs.createWriteStream(tmpZip);
      for (const p of partPaths) {
        await new Promise((resolve, reject) => {
          const rs = fs.createReadStream(p);
          rs.pipe(out, { end: false });
          rs.on('end', resolve); rs.on('error', reject);
        });
      }
      await new Promise((resolve) => out.end(resolve));
      extractExeFromZip(tmpZip, stagedPath);
    } else {
      const a = info.assets[0];
      const r = await downloadToFile(a.downloadUrl, stagedPath, version, tick);
      if (r.received !== a.size) throw new Error('The downloaded update was incomplete, so it was not installed. Please try again.');
      if (a.sha256 && r.sha256 !== a.sha256) throw new Error('The downloaded update failed its safety check, so it was not installed. Please try again.');
    }
    const fd = fs.openSync(stagedPath, 'r');
    const head = Buffer.alloc(2);
    fs.readSync(fd, head, 0, 2, 0); fs.closeSync(fd);
    if (head.toString('ascii') !== 'MZ' || fs.statSync(stagedPath).size < 1024 * 1024) {
      throw new Error('The downloaded update failed its safety check, so it was not installed. Please try again.');
    }
    cleanupDownloads();
    if (onStatus) onStatus('Update downloaded. Installing...');

    // 1) Normal case: exe folder is writable -> replace in place.
    const oldPath = exePath + '.old';
    let installedPath = null;
    let mode = null;
    try {
      try { fs.unlinkSync(oldPath); } catch (_) {}
      fs.renameSync(exePath, oldPath);
      try {
        fs.copyFileSync(stagedPath, exePath);
      } catch (e) {
        try { fs.renameSync(oldPath, exePath); } catch (_) {}
        throw e;
      }
      installedPath = exePath; mode = 'in-place';
    } catch (e) {
      if (!isPermissionError(e) && e.code !== 'EXDEV') throw e;
    }

    // 2) Read-only folder on Windows: ask for admin rights (UAC prompt).
    const platform = opts.platform || process.platform;
    if (!installedPath && platform === 'win32') {
      if (onStatus) onStatus('The app folder is read-only. Please allow the Windows admin prompt to finish updating...');
      const ok = await elevatedReplace({ stagedPath, exePath, workDir, spawn });
      if (ok) { installedPath = exePath; mode = 'elevated'; }
    }

    // 3) Still not possible (UAC declined): install the updated copy in a
    // writable per-user folder and run that; desktop shortcut points there.
    if (!installedPath) {
      const fallbackDir = ensureWritableDir(
        opts.fallbackDir || path.join(os.homedir(), 'AppData', 'Local', 'A1GiftsDecor'));
      installedPath = path.join(fallbackDir, 'A1-Decoration-Admin.exe');
      fs.copyFileSync(stagedPath, installedPath);
      mode = 'user-folder';
      if (platform === 'win32') createDesktopShortcut({ targetPath: installedPath, workDir, spawn });
      if (onStatus) onStatus('Update installed in your user folder. Restarting the new version...');
    }

    try { fs.unlinkSync(stagedPath); } catch (_) {}
    const child = spawn(installedPath, [], { detached: true, stdio: 'ignore' });
    if (child && child.unref) child.unref();
    setTimeout(quit, 600);
    return { installedPath, mode };
  } catch (e) {
    cleanupDownloads();
    try { fs.unlinkSync(stagedPath); } catch (_) {}
    if (isPermissionError(e)) {
      throw new Error('The update could not be saved because Windows blocked writing. Move the app to your Desktop or Downloads folder, or run it once as administrator, then try again.');
    }
    throw e;
  }
}

module.exports = { selectUpdateAssets, checkForUpdate, downloadAndInstall, extractExeFromZip, pickWorkDir, isPermissionError };
