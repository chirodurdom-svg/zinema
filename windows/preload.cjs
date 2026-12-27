// The narrow door between the pages and the Windows app. The pages ask as if the answers were at hand, so the newest ones are kept here.
const { contextBridge, ipcRenderer } = require('electron');
const now = JSON.parse(ipcRenderer.sendSync('info'));
const event = (n, detail) => window.dispatchEvent(new CustomEvent(n, { detail }));
ipcRenderer.on('downloads', (e, s) => { now.downloads = s; });
ipcRenderer.on('update', (e, s) => { now.update = s; if (JSON.parse(s).ask) event('updateready'); });
ipcRenderer.on('settings', (e, s) => { Object.assign(now, JSON.parse(s)); event('settingschange'); });
ipcRenderer.on('full', (e, is) => { now.full = is; event('fullchange', is); });
ipcRenderer.on('minireturn', (e, u) => event('minireturn', u));
ipcRenderer.on('open', (e, u) => { window.location.assign(u); });
contextBridge.exposeInMainWorld('Shell', {
  info: () => ({ version: now.version, folder: now.folder, free: now.free, full: now.full }), downloads: () => now.downloads, update: () => now.update,
  add: (title, ids) => { const have = JSON.parse(now.downloads).filter((d) => ids.includes(d.id) && d.state !== 'failed').length; if (have === ids.length) return 'Already in Downloads'; ipcRenderer.send('add', title, ids); return '+' + (ids.length - have); },
  mini: process.argv.includes('--zinema-mini'), pip: (op, arg) => ipcRenderer.send('pip', op, arg),
  download: (what, id) => ipcRenderer.send('download', what, id), act: (what) => ipcRenderer.send('act', what),
});
