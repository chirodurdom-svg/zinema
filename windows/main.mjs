// Zinema for Windows: starts the same server as the website, for this PC only, and shows it in a window of its own.
// It adds what a browser cannot do: a list of downloads that can be paused, and updates from GitHub.
import { app, BrowserWindow, Menu, Notification, dialog, ipcMain, screen, shell, utilityProcess } from 'electron';
import { createHash } from 'node:crypto';
import { spawn } from 'node:child_process';
import fs from 'node:fs';
import http from 'node:http';
import net from 'node:net';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const here = path.dirname(fileURLToPath(import.meta.url)), packed = app.isPackaged;
const site = packed ? path.join(process.resourcesPath, 'site') : path.join(here, '..'), bin = packed ? path.join(process.resourcesPath, 'bin') : path.join(here, 'bin');
const version = app.getVersion().replace(/^(\d+\.\d+)\.0$/, '$1');
if (process.env.ZINEMA_DATA) app.setPath('userData', process.env.ZINEMA_DATA);   // only for trying things out beside a real one
const data = app.getPath('userData'), keep = path.join(data, 'windows.json');
let win = null, server = null, port = 0, state = { places: {}, downloads: [], folder: '', auto: true, skip: '', size: null, many: 2, asked: 0, newest: '' };
try { state = { ...state, ...JSON.parse(fs.readFileSync(keep, 'utf8')) }; } catch {}
let saving = 0; const write = () => { clearTimeout(saving); saving = 0; try { fs.writeFileSync(keep + '.tmp', JSON.stringify(state)); fs.renameSync(keep + '.tmp', keep); } catch {} }, save = () => { saving ||= setTimeout(write, 1500); };

if (!app.requestSingleInstanceLock()) app.quit();
app.on('second-instance', () => { if (win) { if (win.isMinimized()) win.restore(); win.focus(); } });
app.setAppUserModelId('app.zinema.windows'); Menu.setApplicationMenu(null);
app.commandLine.appendSwitch('autoplay-policy', 'no-user-gesture-required');   // the tune of the opening

// ---- the server
const free = (p) => new Promise((r) => { const s = net.createServer(); s.once('error', () => r(false)); s.listen(p, '127.0.0.1', () => s.close(() => r(true))); });
async function serve() {
  // The same port each time: what the pages remember belongs to the address.
  for (port = 46730; !(await free(port)); port++) if (port > 46760) throw new Error('No free port on this PC.');
  server = utilityProcess.fork(path.join(site, 'server.mjs'), [], { stdio: 'pipe', serviceName: 'Zinema server', env: { ...process.env, PORT: String(port), PORDA_LAN: '0', PORDA_DATA: data, PORDA_LOCAL: path.join(data, 'local.json'), PATH: bin + ';' + (process.env.PATH || process.env.Path || '') } });
  const log = fs.createWriteStream(path.join(data, 'server.log')); server.stdout.pipe(log); server.stderr.pipe(log);
  server.on('exit', () => { server = null; if (!app.quitting) setTimeout(() => serve().then(() => win?.loadURL(home())).catch(() => {}), 1000); });
  for (let i = 0; i < 200; i++) { if (await new Promise((r) => http.get(`http://127.0.0.1:${port}/api/status`, (x) => { x.resume(); r(x.statusCode === 200); }).on('error', () => r(false)))) return; await new Promise((r) => setTimeout(r, 100)); }
  throw new Error('The part of the app that reads the film servers did not start.');
}
const home = () => `http://localhost:${port}/`;

// ---- downloads: as many at a time as chosen in Settings, each can be paused and goes on where it was
const list = () => state.downloads, live = new Map(), folder = () => state.folder || path.join(app.getPath('videos'), 'Zinema');
const push = () => { win?.webContents.send('downloads', JSON.stringify(list().map(({ path: p, ...d }) => ({ ...d, speed: live.get(d.id)?.speed || 0 })).reverse())); const on = list().filter((d) => d.state === 'running'), all = on.reduce((n, d) => n + d.size, 0); win?.setProgressBar(on.length ? on.reduce((n, d) => n + d.got, 0) / (all || 1) : -1); };
const local = () => { const o = {}; for (const d of list()) if (d.state === 'done') o[d.id] = d.path; try { fs.writeFileSync(path.join(data, 'local.json'), JSON.stringify(o)); } catch {} };
const ask = (p) => new Promise((ok, no) => http.get(`http://127.0.0.1:${port}${p}`, (r) => { let s = ''; r.on('data', (x) => { s += x; }); r.on('end', () => { try { ok(JSON.parse(s)); } catch (e) { no(e); } }); }).on('error', no));
const clean = (s) => s.replace(/[<>:"/\\|?*\x00-\x1f]/g, ' ').replace(/\s+/g, ' ').replace(/[. ]+$/, '').trim().slice(0, 120) || 'Film';
async function add(title, ids) {
  let t; try { t = await ask('/api/item?id=' + encodeURIComponent(title)); } catch { return; } let need = 0;
  for (const g of t.groups || []) for (const f of g.files) {
    if (!ids.includes(f.id) || list().some((d) => d.id === f.id && (d.state !== 'done' || fs.existsSync(d.path)))) continue;
    const dir = t.show ? path.join(folder(), clean(t.title), clean(g.name || 'Episodes')) : folder(); need += f.size;
    state.downloads = list().filter((d) => d.id !== f.id); list().push({ id: f.id, title, name: t.title, label: t.show || t.n > 1 ? f.label : String(t.year || ''), part: t.show ? g.name || 'Episodes' : '', path: path.join(dir, clean(f.name)), size: f.size, got: 0, state: 'queued', error: '' });
  }
  if (need > space()) for (const d of list()) if (d.state === 'queued' && ids.includes(d.id)) { d.state = 'failed'; d.error = 'Not enough space on this drive.'; }
  save(); next();
}
const space = () => { try { let d = folder(); while (!fs.existsSync(d) && path.dirname(d) !== d) d = path.dirname(d); const s = fs.statfsSync(d); return s.bavail * s.bsize; } catch { return Infinity; } };
function next() { while (live.size < Math.min(5, Math.max(1, state.many || 2))) { const d = list().find((x) => x.state === 'queued' && !live.has(x.id)); if (!d) break; fetchOne(d); } push(); }
function fetchOne(d, tries = 0) {
  const part = d.path + '.part', job = { stop: false, speed: 0, req: null }; live.set(d.id, job); d.state = 'running'; d.error = '';
  const done = (st, err = '') => { if (job.over) return; job.over = true; live.delete(d.id); if (list().includes(d)) { d.state = st; d.error = err; } if (st === 'done') local(); save(); next(); };
  const again = (why) => { if (job.over) return; if (job.stop) return done(d.state === 'running' ? 'paused' : d.state); if (tries >= 6) return done('failed', why); job.over = true; job.wait = setTimeout(() => { if (live.get(d.id) === job) { if (job.stop) { live.delete(d.id); next(); } else fetchOne(d, tries + 1); } }, 1500 * (tries + 1)); };
  let at = 0; try { fs.mkdirSync(path.dirname(d.path), { recursive: true }); at = fs.existsSync(part) ? fs.statSync(part).size : 0; } catch { return done('failed', 'The download folder cannot be used. Choose another one in Settings.'); }
  d.got = at; if (at && at === d.size) { try { fs.renameSync(part, d.path); } catch { return done('failed', 'The file could not be finished.'); } return done('done'); }
  job.req = http.get(`http://127.0.0.1:${port}/file/${d.id}?net=1`, { headers: at ? { Range: `bytes=${at}-` } : {} }, (r) => {
    if (r.statusCode !== (at ? 206 : 200)) { r.resume(); if (at && r.statusCode === 200) { try { fs.truncateSync(part, 0); } catch {} } return again('The media server did not send this file.'); }
    const out = fs.createWriteStream(part, { flags: 'a' }); let mark = Date.now(), since = 0;
    r.on('data', (b) => { d.got += b.length; since += b.length; const n = Date.now(); if (n - mark > 900) { job.speed = Math.round((since * 1000) / (n - mark)); mark = n; since = 0; tries = 0; push(); save(); } });
    out.on('error', (e) => { r.destroy(); done('failed', e.code === 'ENOSPC' ? 'This drive is full.' : 'The file could not be written.'); });
    r.on('error', () => out.end()); r.on('aborted', () => out.end()); r.pipe(out);
    out.on('close', () => {
      if (job.over) return; let n = 0; try { n = fs.statSync(part).size; } catch {} d.got = n; if (job.stop) return done(d.state === 'running' ? 'paused' : d.state);
      if (n !== d.size) return again('The connection to the media server broke off.');
      try { fs.renameSync(part, d.path); } catch { return done('failed', 'The file could not be finished.'); }
      done('done'); if (Notification.isSupported() && !win?.isFocused()) { const m = new Notification({ title: d.name, body: `${d.label ? d.label + ' is' : 'It is'} downloaded` }); m.on('click', () => { win?.show(); win?.webContents.send('open', '/downloads'); }); m.show(); }
    });
  });
  job.req.on('error', () => again('The media server did not answer.')); job.req.setTimeout(30000, () => job.req.destroy());
}
function control(what, id) {
  const d = list().find((x) => x.id === id), job = live.get(id); if (!d) return;
  if (what === 'pause' && d.state !== 'done') { d.state = 'paused'; if (job) { job.stop = true; job.req?.destroy(); } }
  if (what === 'resume' && d.state !== 'done') { d.state = 'queued'; if (job) job.stop = false; }
  if (what === 'delete') {   // its file goes too: that is what the button says
    state.downloads = list().filter((x) => x !== d); if (job) { job.stop = true; job.req?.destroy(); }
    setTimeout(() => { for (const f of [d.path, d.path + '.part']) fs.unlink(f, () => {}); }, 400); local();
  }
  save(); setTimeout(next, 100); push();
}

// ---- updates: the newest release on GitHub, checked against its checksum before it is started
const REPO = 'https://github.com/chirodurdom-svg/zinema/releases/latest/download/', from = /^http:\/\/127\.0\.0\.1:\d+\/$/.test(process.env.ZINEMA_UPDATES || '') ? process.env.ZINEMA_UPDATES : REPO;
let up = { state: 'idle', name: '', error: '', progress: 0, size: 0 }, news = null;
const newer = (a, b) => { const x = a.split('.').map(Number), y = b.split('.').map(Number); for (let i = 0; i < 4; i++) if ((x[i] || 0) !== (y[i] || 0)) return (x[i] || 0) > (y[i] || 0); return false; };
const tell = (o) => { up = { ...up, ...o }; win?.webContents.send('update', JSON.stringify({ ...up, ask: (up.state === 'available' || up.state === 'ready') && up.name !== state.skip })); };
async function look(quiet) {
  if (['checking', 'loading'].includes(up.state)) return; tell({ state: 'checking' });
  try {
    const r = await fetch(from + 'version.json', { signal: AbortSignal.timeout(15000), cache: 'no-store' }); if (!r.ok) throw 0; const j = await r.json(); state.asked = Date.now(); state.newest = String(j.name); save();
    if (!j.exe || !newer(j.name, version)) return tell({ state: 'none' }); if (!/^[A-Za-z0-9.-]+\.exe$/.test(j.exe.file)) throw 0;
    news = j.exe; tell({ state: 'available', name: j.name, size: j.exe.size });
  } catch { tell(quiet ? { state: 'idle' } : { state: 'failed', error: 'Could not reach GitHub. Is the internet on?' }); }
}
/** By itself once a day; a version that is known already is offered at every start. */
function daily() { if (!state.auto || ['available', 'ready', 'loading'].includes(up.state)) return; if ((state.newest && newer(state.newest, version)) || Date.now() - (state.asked || 0) > 864e5) look(true); }
async function load() {
  tell({ state: 'loading', progress: 0 }); const f = path.join(app.getPath('temp'), news.file);
  try {
    const r = await fetch(from + news.file); if (!r.ok) throw 0; const h = createHash('sha256'), out = fs.createWriteStream(f); let n = 0, last = -1;
    for await (const b of r.body) { h.update(b); n += b.length; if (!out.write(b)) await new Promise((x) => out.once('drain', x)); const p = Math.min(100, Math.floor((n * 100) / news.size)); if (p !== last) tell({ progress: last = p }); }
    await new Promise((x, no) => { out.on('error', no); out.end(x); }); if (h.digest('hex') !== news.sha256) throw 0;
    tell({ state: 'ready' }); install();
  } catch { tell({ state: 'failed', error: 'The download did not finish. Try again.' }); }
}
function install() { write(); spawn(path.join(app.getPath('temp'), news.file), ['--updated', '/S', '--force-run'], { detached: true, stdio: 'ignore' }).unref(); setTimeout(() => app.quit(), 300); }

// ---- what the pages may ask for
ipcMain.on('info', (e) => { e.returnValue = JSON.stringify({ version, folder: folder(), free: space(), full: !!win?.isFullScreen(), downloads: JSON.stringify(list().map(({ path: p, ...d }) => ({ ...d, speed: 0 })).reverse()), update: JSON.stringify({ ...up, ask: false }) }); });
ipcMain.on('add', (e, title, ids) => { if (typeof title === 'string' && Array.isArray(ids)) add(title, ids.map(String)); });
ipcMain.on('download', (e, what, id) => control(String(what), String(id)));
ipcMain.on('act', async (e, what) => {
  if (mini && e.sender === mini.webContents && !['update', 'skipupdate'].includes(what)) return;   // the small window never moves the large one
  if (what === 'play1' && mini) mini.close();   // one film at a time
  if (what === 'update') { if (up.state === 'available') load(); else if (up.state === 'ready') install(); else look(); }
  if (what === 'skipupdate' && up.name) { state.skip = up.name; save(); tell({}); }
  if (what === 'auto0' || what === 'auto1') { state.auto = what === 'auto1'; save(); }
  if (/^many[1-5]$/.test(what)) { state.many = +what[4]; save(); next(); }
  if (what === 'play1' && was === null) was = win.isFullScreen();   // a film stays inside a small window; the size it had comes back when the film is closed
  if (what === 'play0') { if (was === false && win.isFullScreen()) full(false); was = null; }
  if (what === 'togglefull') full(!win.isFullScreen()); if (what === 'unfull') full(false); if (what === 'min') win.minimize(); if (what === 'close') win.close();
  if (what === 'folder') { const r = await dialog.showOpenDialog(win, { properties: ['openDirectory', 'createDirectory'], defaultPath: folder() }); if (!r.canceled) { state.folder = r.filePaths[0]; save(); win.webContents.send('settings', JSON.stringify({ folder: folder(), free: space() })); } }
});

// Picture in picture: a small window of the app's own, above every other program, playing the same page.
const SMALL = 320;
let mini = null, miniFull = false, ratio = 16 / 9;
function openMini(url, shape) {
  mini?.close(); ratio = Math.min(2.4, Math.max(1.3, shape || 16 / 9)); miniFull = win.isFullScreen();
  const area = screen.getDisplayMatching(win.getBounds()).workArea, most = Math.round(area.width * 0.7), width = Math.min(most, Math.max(SMALL, state.mini || 480)), height = Math.round(width / ratio);
  mini = new BrowserWindow({ x: area.x + area.width - width - 24, y: area.y + area.height - height - 24, width, height, minWidth: SMALL, minHeight: Math.round(SMALL / ratio), maxWidth: most, maxHeight: Math.round(most / ratio), frame: false, show: false, alwaysOnTop: true, fullscreenable: false, maximizable: false, backgroundColor: '#000000', title: 'Zinema, picture in picture', icon: path.join(here, 'build', 'icon.ico'),
    webPreferences: { preload: path.join(here, 'preload.cjs'), contextIsolation: true, sandbox: true, spellcheck: false, backgroundThrottling: false, additionalArguments: ['--zinema-mini'] } });
  const own = mini; own.setAlwaysOnTop(true, 'screen-saver'); own.setAspectRatio(ratio); own.once('ready-to-show', () => own.show());
  own.on('close', () => { state.mini = own.getBounds().width; write(); }); own.on('closed', () => { if (mini === own) mini = null; });
  own.webContents.setWindowOpenHandler(() => ({ action: 'deny' })); own.webContents.on('will-navigate', (e) => e.preventDefault());
  own.loadURL(new URL(url, home()).href);
}
ipcMain.on('pip', (e, op, arg) => {
  if (e.sender === win?.webContents) { if (op === 'open' && /^\/watch\/[\w-]+\/[\w-]+$/.test(arg?.url)) openMini(arg.url, +arg.ratio); return; }
  if (!mini || e.sender !== mini.webContents) return;
  const b = mini.getBounds();
  if (op === 'move') mini.setBounds({ x: b.x + Math.round(+arg.x || 0), y: b.y + Math.round(+arg.y || 0), width: b.width, height: b.height });
  if (op === 'size' && +arg > 0) {   // grows and shrinks about its middle
    const most = Math.round(screen.getDisplayMatching(b).workArea.width * 0.7), width = Math.min(most, Math.max(SMALL, Math.round(b.width * +arg))), height = Math.round(width / ratio);
    mini.setBounds({ x: b.x + Math.round((b.width - width) / 2), y: b.y + Math.round((b.height - height) / 2), width, height });
  }
  if (op === 'back' && /^\/watch\/[\w-]+\/[\w-]+$/.test(arg)) { if (win.isMinimized()) win.restore(); win.show(); win.moveTop(); win.focus(); if (miniFull) full(true); win.webContents.send('minireturn', arg); mini.close(); }
  if (op === 'close') mini.close();
});

// Maximized means full screen here. The buttons of the window are then drawn by the page, at the upper edge.
let was = null, leaving = 0;
function full(on) { if (on) return win.setFullScreen(true); leaving = Date.now(); win.setFullScreen(false); }
async function start() {
  const z = state.size || { width: 1280, height: 820 };
  win = new BrowserWindow({ ...z, minWidth: 380, minHeight: 560, show: false, backgroundColor: '#0c0f14', title: `Zinema version ${version}`, icon: path.join(here, 'build', 'icon.ico'), autoHideMenuBar: true, webPreferences: { preload: path.join(here, 'preload.cjs'), contextIsolation: true, sandbox: true, spellcheck: false } });
  if (state.max) win.setFullScreen(true); win.once('ready-to-show', () => win.show());
  win.on('page-title-updated', (e, t) => { e.preventDefault(); win.setTitle(`${t} version ${version}`); });
  win.on('maximize', () => { if (Date.now() - leaving > 800) setImmediate(() => full(true)); });
  win.on('enter-full-screen', () => win.webContents.send('full', true));
  win.on('leave-full-screen', () => { leaving = Date.now(); if (win.isMaximized()) win.unmaximize(); win.webContents.send('full', false); });
  win.on('closed', () => mini?.close()); win.on('close', () => { state.max = win.isFullScreen() && was !== false; if (!state.max) state.size = win.getNormalBounds(); write(); });
  // Only the own pages are shown here; a link to anywhere else opens in the browser.
  win.webContents.setWindowOpenHandler(({ url }) => { if (/^https:\/\//.test(url)) shell.openExternal(url); return { action: 'deny' }; });
  win.webContents.on('will-navigate', (e, url) => { if (!url.startsWith(home())) { e.preventDefault(); if (/^https:\/\//.test(url)) shell.openExternal(url); } });
  win.webContents.on('before-input-event', (e, i) => { if (i.type === 'keyDown' && i.key === 'F11') { full(!win.isFullScreen()); e.preventDefault(); } if (i.type === 'keyDown' && i.key === 'F5') win.webContents.reload(); });
  try { await serve(); await win.loadURL(home()); } catch (e) { dialog.showErrorBox('Zinema did not start', String(e.message || e)); return app.quit(); }
  for (const d of list()) if (d.state === 'running') d.state = 'queued'; local(); next();
  setTimeout(daily, 4000); setInterval(daily, 3600e3);
}
app.whenReady().then(start); app.on('window-all-closed', () => app.quit());
app.on('before-quit', () => { app.quitting = true; for (const [id, j] of live) { j.stop = true; const d = list().find((x) => x.id === id); if (d) d.state = 'running'; j.req?.destroy(); } write(); server?.kill(); });
