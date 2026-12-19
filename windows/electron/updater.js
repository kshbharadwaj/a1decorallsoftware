// Auto-update supporting single .exe OR split zip parts
// (A1-Gifts-Decor-Admin.zip.part00/01/02...) on GitHub Release.
const fs = require('fs');
const https = require('https');
const http = require('http');
const crypto = require('crypto');
const zlib = require('zlib');
const path = require('path');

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

async function downloadAndInstall(info, { exePath, version, onProgress, spawn, quit }) {
  if (!exePath) throw new Error('Auto-update works in the portable Windows EXE build.');
  const dir = path.dirname(exePath);
  const newPath = exePath + '.new';
  const oldPath = exePath + '.old';
  const tmpZip = path.join(dir, '.a1-update.zip');
  const partPaths = [];
  let done = 0;
  const total = info.size || info.assets.reduce((s, a) => s + a.size, 0);
  const tick = (n) => { done += n; if (onProgress && total > 0) onProgress(Math.min(100, Math.round(done * 100 / total))); };
  const cleanup = () => {
    for (const p of [...partPaths, tmpZip, newPath]) { try { fs.unlinkSync(p); } catch (_) {} }
  };
  try {
    if (info.kind === 'parts') {
      for (const a of info.assets) {
        const p = path.join(dir, '.a1-update-' + a.name);
        partPaths.push(p);
        const r = await downloadToFile(a.downloadUrl, p, version, tick);
        if (r.received !== a.size) throw new Error('The downloaded update was incomplete, so it was not installed. Please try again.');
        if (a.sha256 && r.sha256 !== a.sha256) throw new Error('The downloaded update failed its safety check, so it was not installed. Please try again.');
      }
      // Join parts in order into one zip.
      const out = fs.createWriteStream(tmpZip);
      for (const p of partPaths) {
        await new Promise((resolve, reject) => {
          const rs = fs.createReadStream(p);
          rs.pipe(out, { end: false });
          rs.on('end', resolve); rs.on('error', reject);
        });
      }
      await new Promise((resolve) => out.end(resolve));
      extractExeFromZip(tmpZip, newPath);
    } else {
      const a = info.assets[0];
      const r = await downloadToFile(a.downloadUrl, newPath, version, tick);
      if (r.received !== a.size) throw new Error('The downloaded update was incomplete, so it was not installed. Please try again.');
      if (a.sha256 && r.sha256 !== a.sha256) throw new Error('The downloaded update failed its safety check, so it was not installed. Please try again.');
    }
    // Verify it is a real Windows executable.
    const fd = fs.openSync(newPath, 'r');
    const head = Buffer.alloc(2);
    fs.readSync(fd, head, 0, 2, 0); fs.closeSync(fd);
    if (head.toString('ascii') !== 'MZ' || fs.statSync(newPath).size < 1024 * 1024) {
      throw new Error('The downloaded update failed its safety check, so it was not installed. Please try again.');
    }
    try { fs.unlinkSync(oldPath); } catch (_) {}
    try { fs.renameSync(exePath, oldPath); } catch (_) {
      throw new Error('Could not replace the app file. The folder may be read-only, or another copy of the app is running. Close other copies and try again.');
    }
    try { fs.renameSync(newPath, exePath); } catch (_) {
      try { fs.renameSync(oldPath, exePath); } catch (_) {}
      throw new Error('Could not install the downloaded update, so the current version was kept. Please try again.');
    }
    for (const p of [...partPaths, tmpZip]) { try { fs.unlinkSync(p); } catch (_) {} }
    const child = spawn(exePath, [], { detached: true, stdio: 'ignore' });
    if (child && child.unref) child.unref();
    setTimeout(quit, 600);
  } catch (e) {
    cleanup();
    throw e;
  }
}

module.exports = { selectUpdateAssets, checkForUpdate, downloadAndInstall, extractExeFromZip };
