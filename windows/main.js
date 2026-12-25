// A1 Gifts & Decor - Windows admin app (portable EXE).
// Loads the LIVE web admin, so Orders, multi photo/video editor, drafts,
// Monthly Logins and Change Password always match website/APK with no
// EXE update needed for feature changes. Only the shell lives here.
const { app, BrowserWindow, shell, dialog } = require('electron');
const path = require('path');
const fs = require('fs');
const { spawn } = require('child_process');
const { checkForUpdate, downloadAndInstall } = require('./electron/updater');

// Keep in sync with package.json "version". Bump on each EXE release;
// updater compares release EXE upload time with BUILD_DATE_UTC
// (+ size guard so a fresh build never prompts to update to itself).
const BUILD_VERSION = '8.0';
const BUILD_DATE_UTC = '2026-12-25T05:50:00Z';
const UPDATE_API = 'https://api.github.com/repos/kshbharadwaj/a1decorallsoftware/releases/tags/v4.0';
const ADMIN_URL = 'https://aonegiftsanddecor.pages.dev/admin?v=windows-' + BUILD_VERSION;

let win = null;
let updateBusy = false;
const portableExePath = () => process.env.PORTABLE_EXECUTABLE_FILE || null;

function cleanupOldExe() {
  const exe = portableExePath();
  if (!exe) return;
  for (const suffix of ['.old', '.new']) {
    try { fs.unlinkSync(exe + suffix); } catch (_) { /* not there */ }
  }
}

async function runUpdateCheck() {
  if (updateBusy || !win || win.isDestroyed()) return;
  updateBusy = true;
  try {
    const exe = portableExePath();
    let ownSize = -1;
    try { if (exe) ownSize = fs.statSync(exe).size; } catch (_) { /* dev run */ }
    const info = await checkForUpdate({ apiUrl: UPDATE_API, version: BUILD_VERSION, buildDateUtc: BUILD_DATE_UTC, ownSize });
    if (!info.available || !exe) return; // silent when up to date / dev run
    const choice = await dialog.showMessageBox(win, {
      type: 'info',
      title: 'A1 Gifts & Decor - Update available',
      message: 'A newer version of the Windows app is available.',
      detail: 'Uploaded ' + info.assetUpdatedAt.slice(0, 10) + ' (' + Math.round(info.size / 1048576) + ' MB). Download and install now? The app will restart and keep your sign-in.',
      buttons: ['Update now', 'Later'], defaultId: 0, cancelId: 1,
    });
    if (choice.response !== 0) return;
    const localAppData = process.env.LOCALAPPDATA || app.getPath('appData');
    await downloadAndInstall(info, {
      exePath: exe, version: BUILD_VERSION,
      onProgress: (pct) => { if (win && !win.isDestroyed()) { win.setTitle('A1 Gifts & Decor - Downloading update... ' + pct + '%'); win.setProgressBar(pct / 100); } },
      onStatus: (text) => { if (win && !win.isDestroyed()) win.setTitle('A1 Gifts & Decor - ' + text); },
      workDir: path.join(app.getPath('userData'), 'updates'),
      fallbackDir: path.join(localAppData, 'A1GiftsDecor'),
      spawn, quit: () => app.quit(),
    });
  } catch (_) {
    // Background check: never block the admin on an update failure.
    if (win && !win.isDestroyed()) { win.setTitle('A1 Gifts & Decor'); win.setProgressBar(-1); }
  } finally { updateBusy = false; }
}

const OFFLINE_PAGE = 'data:text/html;charset=utf-8,' + encodeURIComponent(
  '<!doctype html><html><head><meta charset="utf-8"><title>A1 Gifts &amp; Decor</title>' +
  '<style>body{font-family:Segoe UI,Arial,sans-serif;background:#fff0f7;color:#3a1028;display:flex;align-items:center;justify-content:center;height:100vh;margin:0}' +
  '.card{background:#fff;border-radius:28px;padding:36px 40px;text-align:center;box-shadow:0 12px 40px rgba(216,27,96,.18);max-width:420px}' +
  'h1{font-size:22px;margin:0 0 10px}p{color:#8a5a72;line-height:1.5}' +
  'button{background:#e91e7f;color:#fff;border:0;border-radius:999px;padding:13px 34px;font-size:16px;font-weight:600;cursor:pointer}</style></head>' +
  '<body><div class="card"><h1>No internet connection</h1>' +
  '<p>The admin panel loads live from the store website, so it needs internet. Check your connection and try again.</p>' +
  '<button onclick="location.href=\'' + ADMIN_URL + '\'">Try again</button></div></body></html>');

function createWindow() {
  win = new BrowserWindow({
    width: 1280, height: 820, minWidth: 900, minHeight: 600,
    title: 'A1 Gifts & Decor', backgroundColor: '#fff0f7', autoHideMenuBar: true,
    icon: path.join(__dirname, 'assets', 'logo_hires.png'),
    webPreferences: { contextIsolation: true, nodeIntegration: false },
  });
  win.loadURL(ADMIN_URL);
  win.webContents.on('did-fail-load', (_e, code, _desc, url, isMainFrame) => {
    if (isMainFrame && code !== -3 && !String(url).startsWith('data:')) win.loadURL(OFFLINE_PAGE);
  });
  // Admin stays in-app; https links (WhatsApp/order) and tel:/mailto:
  // (Call Customer) open externally. tel: was silently swallowed.
  const openExternal = (url) => {
    if (/^https:\/\//i.test(url) || /^tel:\+?[0-9\s-]+$/i.test(url)
        || /^mailto:[^\s]+$/i.test(url)) shell.openExternal(url);
  };
  win.webContents.setWindowOpenHandler(({ url }) => {
    openExternal(url);
    return { action: 'deny' };
  });
  win.webContents.on('will-navigate', (e, url) => {
    const ok = url.startsWith('https://aonegiftsanddecor.pages.dev/') || url.startsWith('data:');
    if (!ok) { e.preventDefault(); openExternal(url); }
  });
  setTimeout(runUpdateCheck, 6000); // non-blocking, silent on failure
}

if (!app.requestSingleInstanceLock()) {
  app.quit();
} else {
  app.on('second-instance', () => { if (win) { if (win.isMinimized()) win.restore(); win.focus(); } });
  app.whenReady().then(() => {
    cleanupOldExe();
    createWindow();
    app.on('activate', () => { if (BrowserWindow.getAllWindows().length === 0) createWindow(); });
  });
  app.on('window-all-closed', () => { if (process.platform !== 'darwin') app.quit(); });
}
