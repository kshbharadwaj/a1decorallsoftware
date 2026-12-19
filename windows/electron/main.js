// A1 Gifts & Decor v3.2 - premium animated Electron app (Windows portable).
const { app, BrowserWindow, ipcMain, shell, dialog } = require('electron');
const path = require('path');
const fs = require('fs');
const https = require('https');
const crypto = require('crypto');
const { spawn } = require('child_process');

// Auto-update: release title carries the APK version, so compare the EXE
// asset's updated_at with this build date (+ size guard so a freshly
// published build never prompts to update to itself). Bump on each release.
const BUILD_VERSION = '3.2';
const BUILD_DATE_UTC = '2026-12-19T17:45:00Z';
const UPDATE_API = 'https://api.github.com/repos/kshbharadwaj/a1decorallsoftware/releases/tags/v4.0';
const { checkForUpdate: checkUpd, downloadAndInstall: dlInstall } = require('./updater');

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

async function checkForUpdate() {
  const exe = portableExePath();
  let ownSize = -1;
  try { if (exe) ownSize = fs.statSync(exe).size; } catch (_) {}
  return checkUpd({ apiUrl: UPDATE_API, version: BUILD_VERSION, buildDateUtc: BUILD_DATE_UTC, ownSize });
}
async function downloadAndInstall(info, onProgress) {
  return dlInstall(info, { exePath: portableExePath(), version: BUILD_VERSION, onProgress, spawn, quit: () => app.quit() });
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
