// A1 Gifts & Decor v3.4 - premium animated Electron app (Windows portable).
const { app, BrowserWindow, ipcMain, shell, dialog, safeStorage } = require('electron');
const path = require('path');
const fs = require('fs');
const https = require('https');
const crypto = require('crypto');
const { spawn } = require('child_process');

// Auto-update: release title carries the APK version, so compare the EXE
// asset's updated_at with this build date (+ size guard so a freshly
// published build never prompts to update to itself). Bump on each release.
const BUILD_VERSION = '3.4';
const BUILD_DATE_UTC = '2026-12-20T03:55:00Z';
const UPDATE_API = 'https://api.github.com/repos/kshbharadwaj/a1decorallsoftware/releases/tags/v4.0';
const { checkForUpdate: checkUpd, downloadAndInstall: dlInstall } = require('./updater');

let win = null;
let updateBusy = false;

// Test hook: allow an isolated userData folder (relaunch persistence test).
if (process.env.A1_USER_DATA) {
  try { app.setPath('userData', process.env.A1_USER_DATA); } catch (_) { /* keep default */ }
}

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

/* ---- remembered sign-in, stored in userData (NOT localStorage) ----
   Portable builds unpack to a temp folder each launch, and Chromium
   localStorage for file:// pages is not reliable there, so the session
   token lives in a file under app.getPath('userData') (%APPDATA% on
   Windows), encrypted with safeStorage (DPAPI) when available. */
function sessionFile() {
  return path.join(app.getPath('userData'), 'a1-session.json');
}
function readSession() {
  try {
    const raw = JSON.parse(fs.readFileSync(sessionFile(), 'utf8'));
    if (!raw || typeof raw.data !== 'string') return null;
    let text;
    if (raw.enc) {
      if (!safeStorage.isEncryptionAvailable()) return null;
      text = safeStorage.decryptString(Buffer.from(raw.data, 'base64'));
    } else {
      text = Buffer.from(raw.data, 'base64').toString('utf8');
    }
    const s = JSON.parse(text);
    if (!s || typeof s !== 'object') return null;
    return {
      token: typeof s.token === 'string' ? s.token : '',
      user: (s.user && typeof s.user === 'object') ? s.user : null,
      username: typeof s.username === 'string' ? s.username : '',
      dark: s.dark === true,
      remember: s.remember !== false,
    };
  } catch (_) { return null; }
}
function writeSession(s) {
  const clean = {
    token: typeof s?.token === 'string' ? s.token.slice(0, 512) : '',
    user: (s?.user && typeof s.user === 'object') ? s.user : null,
    username: typeof s?.username === 'string' ? s.username.slice(0, 128) : '',
    dark: s?.dark === true,
    remember: s?.remember !== false,
    savedAt: new Date().toISOString(),
  };
  const text = JSON.stringify(clean);
  let payload;
  if (safeStorage.isEncryptionAvailable()) {
    payload = { v: 1, enc: true, data: safeStorage.encryptString(text).toString('base64') };
  } else {
    payload = { v: 1, enc: false, data: Buffer.from(text, 'utf8').toString('base64') };
  }
  const file = sessionFile();
  fs.mkdirSync(path.dirname(file), { recursive: true });
  const tmp = file + '.tmp';
  fs.writeFileSync(tmp, JSON.stringify(payload), { mode: 0o600 });
  fs.renameSync(tmp, file);
  return true;
}
function clearSession() {
  // Keep username + dark preference, drop only the token.
  const prev = readSession();
  try {
    writeSession({ token: '', user: null, username: prev?.username || '', dark: !!prev?.dark, remember: true });
  } catch (_) {
    try { fs.unlinkSync(sessionFile()); } catch (_) { /* already gone */ }
  }
  return true;
}

async function checkForUpdate() {
  const exe = portableExePath();
  let ownSize = -1;
  try { if (exe) ownSize = fs.statSync(exe).size; } catch (_) {}
  return checkUpd({ apiUrl: UPDATE_API, version: BUILD_VERSION, buildDateUtc: BUILD_DATE_UTC, ownSize });
}
async function downloadAndInstall(info, onProgress) {
  // Downloads go to userData (always writable), never beside the exe,
  // which may sit in a read-only folder like Program Files.
  const localAppData = process.env.LOCALAPPDATA || app.getPath('appData');
  return dlInstall(info, {
    exePath: portableExePath(),
    version: BUILD_VERSION,
    onProgress,
    onStatus: sendUpdateStatus,
    workDir: path.join(app.getPath('userData'), 'updates'),
    fallbackDir: path.join(localAppData, 'A1GiftsDecor'),
    spawn,
    quit: () => app.quit(),
  });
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
    { query: demo ? { demo: '1', tab, dark: process.env.A1_DARK === '1' ? '1' : '' } : {} });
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
ipcMain.handle('session-get', () => readSession());
ipcMain.handle('session-set', (_e, s) => {
  try { writeSession(s); return { ok: true }; }
  catch (e) { return { ok: false, error: e.message }; }
});
ipcMain.handle('session-clear', () => {
  try { clearSession(); return { ok: true }; }
  catch (e) { return { ok: false, error: e.message }; }
});
