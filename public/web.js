// The website and the Windows app show the same pages as the Android app. There the phone answers through window.Native;
// here this file does, with what a browser can keep. The Windows app adds downloads and updates through window.Shell.
const shell = window.Shell || null;
const read = (k, d) => { try { return JSON.parse(localStorage.getItem('porda.' + k)) ?? d; } catch { return d; } }, write = (k, v) => { try { localStorage.setItem('porda.' + k, JSON.stringify(v)); } catch {} }, drop = (k) => localStorage.removeItem('porda.' + k);
const OWN = { progress: {}, eps: {}, at: {}, list: [], watched: [], searches: [], tracks: {} }, PERSONAL = ['name', 'avatar', 'theme'];
const PLAYER = { autonext: '1', fit: '0', speed: '1', skip: '10', audio: '', timeleft: '0', nightsound: '0', voicelevel: '60', boost: '1', bmute: '1', block: '1', bskip: '1', baudio: '1', bsubs: '1', bfit: '1', bmore: '1', bpip: '1', preview: '1', bsleep: '1', blist: '1', suboff: '0', subs: '', subsize: '100', subcolor: 'FFFFFF', subpos: '0', subback: '0', subedge: 'shadow' };
const OTHER = { theme: 'light', avatar: '0', name: '', glass: 'auto', hidewatched: '0', kidsanime: '0', autoupdate: '1', introsound: '1', parallel: '2', smart: '0' };
/** Rows of the Settings pages that only mean something on a phone. */
const PHONE = ['pip', 'background', 'audiosync', 'rotlock', 'gbright', 'gvolume', 'gseek', 'gtap', 'ghold', 'holdspeed', 'alerts', 'lock', 'tmdb', 'clearpictures', 'wifi', 'screenoff', 'night', 'autodelete', 'deleteafter', 'autoget', ...(shell ? [] : ['place', 'storage', 'autoupdate', 'update', 'version'])];
const who = () => read('people', { now: 'main', all: [{ id: 'main', kids: false }], pin: '' }), key = (k, p = who().now) => (p === 'main' ? k : p + ':' + k);
const event = (n, detail) => dispatchEvent(new CustomEvent(n, { detail }));
/** Keeps a child out, not a thief: whoever can open the browser's own tools can read everything here anyway. */
const seal = (s) => { let h = 7; for (const c of 'zinema' + s) h = (Math.imul(h, 31) + c.charCodeAt(0)) >>> 0; return h.toString(36); };
const setting = (k, p) => read(PERSONAL.includes(k) ? key('set.' + k, p) : 'set.' + k, null) ?? PLAYER[k] ?? OTHER[k] ?? '';
const pick = (accept, then) => { const i = document.createElement('input'); i.type = 'file'; i.accept = accept; i.onchange = () => i.files[0] && then(i.files[0]); i.click(); };
let photo = '';

export const native = {
  web: true, shell: !!shell, mini: !!shell?.mini, pip: (op, arg) => shell?.pip(op, arg), hide: new Set(PHONE), tv: () => false, ready() {},
  state: () => JSON.stringify(Object.fromEntries(Object.entries(OWN).map(([k, d]) => [k, read(key(k), d)]))),
  put: (k, v) => write(key(k), JSON.parse(v)),
  forget(id) { for (const k of ['progress']) { const o = read(key(k), {}); delete o[id]; write(key(k), o); } write(key('watched'), read(key('watched'), []).filter((x) => x !== id)); },
  track(title, kind, v) { const t = read(key('tracks'), {}); if (v === undefined) return t[title]?.[kind]; (t[title] ??= {})[kind] = v; write(key('tracks'), t); },
  setting, settings: () => JSON.stringify({ ...Object.fromEntries([...Object.keys(PLAYER), ...Object.keys(OTHER)].map((k) => [k, setting(k)])), smart: Object.values(read(key('tracks'), {})).some((x) => x.m === '1') ? '1' : '0', place: 'folder', places: shell ? [{ id: 'folder', name: shell.info().folder, free: shell.info().free }] : [], free: shell ? shell.info().free : -1, wifi: false, pictures: 0, version: shell ? shell.info().version : '' }),
  // Smart download is chosen series by series in the player; off in Settings is off for all of them.
  set(k, v) { if (k === 'smart') { if (v === '0') { const t = read(key('tracks'), {}); for (const x of Object.values(t)) if (x.m) x.m = '0'; write(key('tracks'), t); } return; } write(PERSONAL.includes(k) ? key('set.' + k) : 'set.' + k, v); if (k === 'autoupdate') shell?.act('auto' + v); if (k === 'parallel') shell?.act('many' + v); },
  profiles() { const w = who(), me = w.all.find((x) => x.id === w.now) || w.all[0]; return JSON.stringify({ now: me.id, kids: me.kids, pin: !!w.pin, all: w.all.map((x) => ({ ...x, name: setting('name', x.id), avatar: setting('avatar', x.id) })) }); },
  person(what, a, b) {
    const w = who(), me = w.all.find((x) => x.id === w.now);
    if (what === 'switch') { if (me.kids && w.pin && seal(b) !== w.pin) return 'That is not the PIN'; w.now = a; write('people', w); location.assign('/'); return ''; }
    if (me.kids) return 'Not in a kids profile';
    if (what === 'add') { if (a === '1' && !w.pin) return 'Set a PIN first'; if (w.all.length > 7) return 'Eight profiles are the most'; const id = 'p' + Date.now().toString(36); w.all.push({ id, kids: a === '1' }); write('people', w); write(id + ':set.name', b); write(id + ':set.avatar', String((w.all.length * 5) % 12)); }
    if (what === 'remove') { w.all = w.all.filter((x) => x.id !== a); write('people', w); Object.keys(localStorage).filter((k) => k.startsWith(`porda.${a}:`)).forEach((k) => localStorage.removeItem(k)); }
    if (what === 'unpin') { w.pin = ''; write('people', w); }
    if (what === 'pin') { if (w.pin && seal(a) !== w.pin) return 'That is not the current PIN'; if (!/^\d{4}$/.test(b)) return 'A PIN has 4 digits'; w.pin = seal(b); write('people', w); }
    return '';
  },
  /** The server this browser looks at; empty is the one of the house. */
  src: () => { const s = read('src', ''); return s === 'main' ? '' : s; }, forgetSrc: () => drop('src'),
  async server(what, id) {
    const post = async (u, o) => { const r = await fetch(u, { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(o) }), j = await r.json(); if (j.error) throw new Error(j.error); return j; };
    if (what === 'use') { write('src', id); location.assign('/'); }
    if (what === 'save') { const { id: n } = await post('/api/server-save', { key: id }); write('src', n); location.assign('/'); }
    if (what === 'remove') { await post('/api/server-remove', { id }); if (native.src() === id) { drop('src'); location.assign('/'); } } return '';
  },
  serverTry: async (url, user, pass) => (await fetch('/api/server-try', { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ url, user, pass }) })).json(),
  kid: () => { const w = who(); return !!w.all.find((x) => x.id === w.now)?.kids; },
  /** What a kids profile may see, as the server wants it. */
  only() { const w = who(); return w.all.find((x) => x.id === w.now)?.kids ? (setting('kidsanime') === '1' ? '2' : '1') : ''; },
  picture: () => photo, face: (id) => read(key('photo', id || who().now), ''),
  crop(x, y, part) { const i = new Image(); i.onload = () => { const s = part * Math.min(i.naturalWidth, i.naturalHeight), c = document.createElement('canvas'); c.width = c.height = 240; c.getContext('2d').drawImage(i, x * i.naturalWidth, y * i.naturalHeight, s, s, 0, 0, 240, 240); write(key('photo'), c.toDataURL('image/jpeg', 0.85)); native.set('avatar', 'photo' + Date.now()); event('settingschange'); }; i.src = photo; },
  wifiOnly: () => false, setWifiOnly() {}, tmdb: () => '', play: (id, f) => event('openfilm', `/watch/${id}${f ? '/' + f : ''}`),
  downloads: () => (shell ? shell.downloads() : '[]'),
  download(what, file, title) {
    if (what === 'play') { const d = JSON.parse(shell.downloads()).find((x) => x.id === file); if (d) native.play(d.title, file); return ''; }
    if (what === 'add') return native.season(title, file).replace(/^\+.*/, '');
    shell?.download(what, file); return '';
  },
  season(title, files) {
    const l = files.split(',');
    if (shell) return shell.add(title, l);
    l.forEach((f, n) => setTimeout(() => { const a = document.createElement('a'); a.href = '/file/' + f; a.download = ''; document.body.append(a); a.click(); a.remove(); }, n * 700)); return '+' + l.length;
  },
  /** Smart download: is it on for this series, and does the next episode still have to come? @return 'yes' once it is in the line */
  smart(title, file, next) {
    const l = JSON.parse(native.downloads()); if (native.track(title, 'm') !== '1' || !next) return '';
    if (l.some((d) => d.id === next)) return 'had'; shell.add(title, [next]); return 'yes';
  },
  update: () => (shell ? shell.update() : '{"state":"idle","ask":false}'),
  act(what) {
    if (what === 'photo') pick('image/*', (f) => { const r = new FileReader(); r.onload = () => { photo = r.result; event('photopicked'); }; r.readAsDataURL(f); });
    if (what === 'sync') fetch('/api/sync', { method: 'POST' }).catch(() => {});
    if (what === 'clearhistory') for (const k of ['progress', 'eps', 'at', 'watched']) drop(key(k));
    if (what === 'resetplayer') Object.keys(PLAYER).forEach((k) => drop('set.' + k));
    if (what === 'backup') { const a = document.createElement('a'); a.href = URL.createObjectURL(new Blob([JSON.stringify({ zinema: 'web', data: Object.fromEntries(Object.entries(localStorage).filter(([k]) => k.startsWith('porda.'))) })], { type: 'application/json' })); a.download = 'zinema-backup.json'; a.click(); }
    if (what === 'restore') pick('.json,application/json', async (f) => { try { const j = JSON.parse(await f.text()); if (j.zinema !== 'web' || !j.data) throw 0; Object.keys(localStorage).filter((k) => k.startsWith('porda.')).forEach((k) => localStorage.removeItem(k)); for (const [k, v] of Object.entries(j.data)) if (k.startsWith('porda.')) localStorage.setItem(k, v); location.assign('/'); } catch { alert('This is not a backup of this website.'); } });
    if (what === 'voice' && window.webkitSpeechRecognition) { const r = new webkitSpeechRecognition(); r.lang = navigator.language; r.onresult = (e) => event('voice', e.results[0][0].transcript); try { r.start(); } catch {} }
    if (['update', 'skipupdate', 'folder', 'play1', 'play0', 'togglefull', 'min', 'unfull', 'close'].includes(what)) shell?.act(what);
  },
  voice: !shell && !!window.webkitSpeechRecognition && window.isSecureContext,
};
