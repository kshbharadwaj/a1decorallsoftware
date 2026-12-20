const { contextBridge, ipcRenderer } = require('electron');

contextBridge.exposeInMainWorld('a1', {
  checkUpdate: () => ipcRenderer.invoke('update-check'),
  installUpdate: (info) => ipcRenderer.invoke('update-install', info),
  openExternal: (url) => ipcRenderer.invoke('open-external', url),
  appVersion: () => ipcRenderer.invoke('app-version'),
  getSession: () => ipcRenderer.invoke('session-get'),
  setSession: (s) => ipcRenderer.invoke('session-set', s),
  clearSession: () => ipcRenderer.invoke('session-clear'),
  onUpdateStatus: (fn) => ipcRenderer.on('update-status', (_e, text) => fn(text)),
  onUpdateAvailable: (fn) => ipcRenderer.on('update-available', (_e, info) => fn(info)),
  onUpdateError: (fn) => ipcRenderer.on('update-error', (_e, msg) => fn(msg)),
});
