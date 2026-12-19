// A1 Gifts & Decor v3.0 - premium animated Electron app (Windows portable).
const { app, BrowserWindow, ipcMain, shell, dialog } = require('electron');
const path = require('path');
const fs = require('fs');
const https = require('https');
const crypto = require('crypto');
const { spawn } = require('child_process');

// Auto-update: release title carries the APK version, so compare the EXE
// asset's updated_at with this build date (+ size guard so a freshly
// published build never prompts to update to itself). Bump on each release.
const BUILD_VERSION = '3.1';
const BUILD_DATE_UTC = '2026-12-19T16:51:00Z';
const UPDATE_API = 'https://api.github.com/repos/kshbharadwaj/a1decorallsoftware/releases/tags/v4.0';
const UPDATE_ASSET = 'A1-Decoration-Admin.exe';

let win = null;
let updateBusy = false;

function portableExePath() {
  return process.env.PORTABLE_EXECUTABLE_FILE || null;
}
function cleanupOldExe() {
  const exe = portableExePath();
  if (!exe) return;
  for (const suffix of ['.old', '.new']) {
    try { fs.unlinkSync(exe + suffix); } catch (_) { /* not there */ }
  }
}

function httpsGet(url, headers, redirects = 0) {
  return new Promise((resolve, reject) => {
    if (redirects > 5) return reject(new Error('Too many redirects from the update server.'));
    if (!url.startsWith('https://')) return reject(new Error('Update server sent an insecure redirect.'));
    const req = https.get(url, { headers: { 'User-Agent': `A1DecorationAdmin/${BUILD_VERSION} (Windows)`, ...headers } }, (res) => {
      if ([301, 302, 303, 307, 308].includes(res.statusCode)) {
        res.resume();
        const loc = res.headers.location;
        if (!loc) return reject(new Error('Update server sent an empty redirect.'));
        return resolve(httpsGet(new URL(loc, url).toString(), headers, redirects + 1));
      }
      if (res.statusCode !== 200) {
        res.resume();
        return reject(new Error(`Update server replied with error ${res.statusCode}. Please try again later.`));
      }
      resolve(res);
    });
    req.setTimeout(30000, () => req.destroy(new Error('Network timed out. Check your internet connection.')));
    req.on('error', reject);
  });
}

async function checkForUpdate() {
  const res = await httpsGet(UPDATE_API, { Accept: 'application/vnd.github+json' });
  const chunks = [];
  for await (const c of res) chunks.push(c);
  const data = JSON.parse(Buffer.concat(chunks).toString('utf8'));
  const asset = (data.assets || []).find((a) => a.name === UPDATE_ASSET);
  if (!asset) throw new Error('The Windows app update file was not found on the server.');
  const exe = portableExePath();
  let ownSize = -1;
  try { if (exe) ownSize = fs.statSync(exe).size; } catch (_) {}
  const available = Date.parse(asset.updated_at) > Date.parse(BUILD_DATE_UTC)
    && asset.size !== ownSize;
  return {
    available,
    releaseName: data.name || '',
    assetUpdatedAt: asset.updated_at,
    downloadUrl: asset.browser_download_url,
    size: asset.size,
    sha256: (asset.digest || '').startsWith('sha256:') ? asset.digest.slice(7).toLowerCase() : '',
    currentVersion: BUILD_VERSION,
  };
}

async function downloadAndInstall(info, onProgress) {
  const exe = portableExePath();
  if (!exe) throw new Error('Auto-update works in the portable Windows EXE build.');
  const newPath = exe + '.new';
  const oldPath = exe + '.old';
  const res = await httpsGet(info.downloadUrl, { Accept: 'application/octet-stream' });
  const hash = crypto.createHash('sha256');
  let received = 0;
  await new Promise((resolve, reject) => {
    const out = fs.createWriteStream(newPath);
    res.on('data', (chunk) => {
      received += chunk.length;
      hash.update(chunk);
      if (onProgress && info.size > 0) onProgress(Math.min(100, Math.round(received * 100 / info.size)));
    });
    res.pipe(out);
    out.on('finish', resolve);
    out.on('error', reject);
    res.on('error', reject);
  });
  const fail = (msg) => { try { fs.unlinkSync(newPath); } catch (_) {} throw new Error(msg); };
  if (received !== info.size) fail('The downloaded update was incomplete, so it was not installed. Please try again.');
  if (info.sha256 && hash.digest('hex') !== info.sha256) {
    fail('The downloaded update failed its safety check, so it was not installed. Please try again.');
  }
  try { fs.unlinkSync(oldPath); } catch (_) {}
  try {
    fs.renameSync(exe, oldPath);
  } catch (_) {
    fail('Could not replace the app file. The folder may be read-only, or another copy of the app is running. Close other copies and try again.');
  }
  try {
    fs.renameSync(newPath, exe);
  } catch (_) {
    try { fs.renameSync(oldPath, exe); } catch (_) {}
    fail('Could not install the downloaded update, so the current version was kept. Please try again.');
  }
  const child = spawn(exe, [], { detached: true, stdio: 'ignore' });
  child.unref();
  setTimeout(() => app.quit(), 600);
}

function sendUpdateStatus(text) {
  if (win && !win.isDestroyed()) win.webContents.send('update-status', text);
}

async function runUpdateCheck(manual) {
  if (updateBusy) return { ok: false, error: 'An update check is already running.' };
  updateBusy = true;
  sendUpdateStatus('Checking for updates...');
  try {
    const info = await checkForUpdate();
    updateBusy = false;
    if (info.available) {
      sendUpdateStatus(`Update available (uploaded ${info.assetUpdatedAt.slice(0, 10)}).`);
      if (win && !win.isDestroyed()) win.webContents.send('update-available', info);
    } else {
      sendUpdateStatus(`You are up to date (v${BUILD_VERSION}).`);
    }
    return { ok: true, info };
  } catch (e) {
    updateBusy = false;
    sendUpdateStatus(`Could not check for updates. ${e.message}`);
    if (manual && win && !win.isDestroyed()) win.webContents.send('update-error', e.message);
    return { ok: false, error: e.message };
  }
}

function createWindow() {
  win = new BrowserWindow({
    width: 1320, height: 860, minWidth: 1024, minHeight: 680,
    title: 'A1 Gifts & Decor',
    backgroundColor: '#fff0f7',
    autoHideMenuBar: true,
    icon: path.join(__dirname, 'assets', 'logo_hires.png'),
    webPreferences: {
      preload: path.join(__dirname, 'preload.js'),
      contextIsolation: true,
      nodeIntegration: false,
    },
  });
  const demo = process.env.A1_DEMO === '1';
  const tab = process.env.A1_TAB || '';
  win.loadFile(path.join(__dirname, 'src', 'index.html'),
    { query: demo ? { demo: '1', tab } : {} });
  win.webContents.setWindowOpenHandler(({ url }) => {
    shell.openExternal(url);
    return { action: 'deny' };
  });
  if (process.env.A1_SHOT) {
    win.webContents.once('did-finish-load', () => {
      setTimeout(async () => {
        try {
          const img = await win.webContents.capturePage();
          fs.writeFileSync(process.env.A1_SHOT, img.toPNG());
        } catch (e) { console.error('shot failed', e); }
        app.quit();
      }, Number(process.env.A1_SHOT_DELAY || 3500));
    });
  } else if (!demo) {
    // Background startup update check (non-blocking, silent on failure).
    setTimeout(() => runUpdateCheck(false), 5000);
  }
}

app.whenReady().then(() => {
  cleanupOldExe();
  createWindow();
  app.on('activate', () => {
    if (BrowserWindow.getAllWindows().length === 0) createWindow();
  });
});
app.on('window-all-closed', () => {
  if (process.platform !== 'darwin') app.quit();
});

ipcMain.handle('update-check', () => runUpdateCheck(true));
ipcMain.handle('update-install', async (_e, info) => {
  if (updateBusy) return { ok: false, error: 'An update is already running.' };
  updateBusy = true;
  sendUpdateStatus('Downloading update... 0%');
  try {
    await downloadAndInstall(info, (pct) => sendUpdateStatus(`Downloading update... ${pct}%`));
    sendUpdateStatus('Update installed. Restarting...');
    return { ok: true };
  } catch (e) {
    updateBusy = false;
    sendUpdateStatus(`Update failed. ${e.message}`);
    return { ok: false, error: e.message };
  }
});
ipcMain.handle('open-external', (_e, url) => shell.openExternal(url));
ipcMain.handle('app-version', () => BUILD_VERSION);
