import { leaveRoom, openPlayer, touchStart, esc, get as ask, clock } from '/player.js';
import { native as web } from '/web.js';
import { lens, everywhere as panes } from '/lens.js';
import { intro } from '/intro.js';
import { drop, lively, pullable } from '/touch.js';
import { choices } from '/choices.js';
import { FACES, character } from '/faces.js';
const $ = (s, r = document) => r.querySelector(s), main = $('#main'), q = $('#q'), scope = $('#scope');
let status = { cats: [] }, version = 0, run = 0, closePlayer = null, heroTimer = 0, watcher = null, behind = null;
// In the Android app the pages are the same, but playing, progress and downloads belong to the phone.
const native = window.Native || web, WEB = !!native.web, wideScreen = matchMedia('(min-width:761px)'), WIDE = WEB && wideScreen.matches, SAVES = !WEB || native.shell, OWN = ['progress', 'eps', 'at', 'list', 'watched', 'searches'];
if (WEB) wideScreen.addEventListener('change', () => location.reload());
/** The phone knows who is watching. The server does not, so the website says it with the question and marks the answer. */
async function get(u) {
  if (!WEB) return ask(u); const o = native.only(), more = [o && 'only=' + o, native.src() && 'src=' + native.src()].filter(Boolean).join('&'), a = await ask(more ? u + (u.includes('?') ? '&' : '?') + more : u), hide = native.setting('hidewatched') === '1', seen = new Set(store.read('watched', [])), p = store.read('progress', {}), h = /[?&]h=1/.test(u);
  const mark = (l, out) => { for (const i of l) if (seen.has(i.id) || p[i.id]?.done) i.seen = true; return out ? l.filter((i) => !i.seen) : l; };
  if (Array.isArray(a)) return mark(a); if (a.items) a.items = mark(a.items, h || (hide && u.startsWith('/api/list'))); if (a.rows) a.rows.forEach((x) => { x.items = mark(x.items, hide); }); if (a.like) mark(a.like); return a;
}
const store = { read(k, d) { if (native && OWN.includes(k)) return JSON.parse(native.state())[k] ?? d; try { return JSON.parse(localStorage.getItem('porda.' + k)) ?? d; } catch { return d; } }, write(k, v) { if (native && OWN.includes(k)) return native.put(k, JSON.stringify(v)); try { localStorage.setItem('porda.' + k, JSON.stringify(v)); } catch {} } };
if (!WEB) try { const old = JSON.parse(localStorage.getItem('porda.list') || '[]'); if (old.length && !store.read('list', []).length) store.write('list', old); localStorage.removeItem('porda.list'); } catch {}
const people = () => JSON.parse(native.profiles());
const kid = () => !!native && people().kids;
/** The choices of the filter, as they travel in the address and to the phone. */
const FILTER = ['y', 'r', 'd', 'nc', 'h', 'g', 'k'];
const GENRES = [[28, 'Action'], [12, 'Adventure'], [16, 'Animation'], [35, 'Comedy'], [80, 'Crime'], [99, 'Documentary'], [18, 'Drama'], [10751, 'Family'], [14, 'Fantasy'], [36, 'History'], [27, 'Horror'], [10402, 'Music'], [9648, 'Mystery'], [10749, 'Romance'], [878, 'Science Fiction'], [53, 'Thriller'], [10752, 'War'], [37, 'Western'], [10764, 'Reality'], [10767, 'Talk and News']];
const chosen = (p) => FILTER.filter((k) => p.get(k)).map((k) => `&${k}=${encodeURIComponent(p.get(k))}`).join('');
const MINE = native ? 'watchlist' : 'my list';
const label = (k) => status.cats.find((c) => c.key === k)?.label || k;
const size = (b) => (b > 1e9 ? (b / 1e9).toFixed(1) + ' GB' : Math.round(b / 1e6) + ' MB');
const years = (i) => (i.year ? i.year + (i.end ? '–' + i.end : '') : '');
const resName = (r) => (r === 2160 ? '4K' : r ? r + 'p' : '');

/** The poster as large as there is one. On the phone that is what /frame gives. */
const art = (i) => (WEB ? `/img/${i.id}?w=1600&v=${i.art}2` : `/frame/${i.id}?w=1600`);
const picture = (i, w = 320) => `<b>${esc(i.title)}</b><img class="wait" loading="lazy" decoding="async" alt="" src="/img/${i.id}?w=${w}&v=${i.art}2">`;
main.addEventListener('load', (e) => e.target.classList?.remove('wait'), true);
main.addEventListener('error', (e) => {
  const i = e.target; if (i.tagName !== 'IMG') return;
  const n = +(i.dataset.try || 0); if (n >= 3) return i.remove();
  i.dataset.try = n + 1; i.classList.add('wait');
  setTimeout(() => { if (i.isConnected) i.src = i.src.replace(/&try=\d+$/, '') + '&try=' + (n + 1); }, 2000 * (n + 1));
}, true);
function card(i, { progress, href, remove, cat = true } = {}) {
  return `<a class="card" href="${href || '/t/' + i.id}" title="${esc(i.title)}"><div class="pic">${picture(i)}${i.cam ? '<span class="tag cam">CAM</span>' : ''}${i.seen ? `<span class="tag seen" title="Watched">${pic(ICONS.check)}</span>` : ''}${i.res && !remove ? `<span class="tag">${resName(i.res)}</span>` : ''}${remove ? `<button class="x" data-remove="${i.id}" aria-label="Remove ${esc(i.title)}">×</button>` : ''}${progress ? `<div class="bar2"><i style="width:${progress}%"></i></div>` : ''}</div>
  <h3>${esc(i.title)}</h3><p>${[i.rank && '#' + i.rank, years(i), cat && esc(i.catLabel)].filter(Boolean).join(' · ')}</p></a>`;
}
const strip = (items, o, more) => `<div class="track"><button class="arrow l" aria-label="Scroll back" tabindex="-1" disabled>‹</button><div class="strip">${items.map((i) => card(i, typeof o === 'function' ? o(i) : o)).join('')}${native && more ? `<a class="card last" href="${more}"><div class="pic"><i>${pic(ICONS.right)}</i><b>See all</b></div></a>` : ''}</div><button class="arrow r" aria-label="Scroll forward" tabindex="-1">›</button></div>`;
const row = (title, items, more, o) => (items.length ? `<section class="row"><header><h2>${esc(title)}</h2>${more ? `<a href="${more}">See all${native ? `<i>${pic(ICONS.right)}</i>` : ''}</a>` : ''}</header>${strip(items, o, more)}</section>` : '');
let arrowed = 0;
if (WEB) main.addEventListener('scroll', (e) => { const s = e.target; if (!s.classList?.contains('strip') || arrowed) return; arrowed = requestAnimationFrame(() => { arrowed = 0; s.previousElementSibling.disabled = s.scrollLeft < 8; s.nextElementSibling.disabled = s.scrollLeft + s.clientWidth > s.scrollWidth - 8; }); }, { capture: true, passive: true });

// ---- pages
const pages = {
  async home() {
    const seen = store.read('progress', {}), last = Object.entries(seen).filter(([, p]) => !p.done).sort((a, b) => b[1].at - a[1].at).slice(0, 60);   // some may belong to another server
    const [h, every] = await Promise.all([get('/api/home'), last.length ? get('/api/cards?ids=' + last.map((x) => x[0]).join()) : []]);
    const going = every.slice(0, 20);
    if (!h.hero.length && !h.rows.some((r) => r.items.length)) return `<div class="page"><h1>Getting the list of films</h1><p class="note">The first time takes about 15 seconds. This page fills in by itself.</p></div>`;
    const flow = !native.tv() && h.hero.length ? (h.hero.length > 2 ? [h.hero.at(-1), ...h.hero.slice(0, -1)] : h.hero) : null;   // the first one starts in the middle
    if (flow) after = () => startFlow();
    return (flow ? `<div class="flowbox"><section class="flow" aria-label="Highlights">${flow.map((i, n) => `<a class="fcard" href="/t/${i.id}" data-id="${i.id}" draggable="false"><div class="fin"><img alt="" draggable="false" ${n > 2 ? 'loading="lazy"' : ''} decoding="async" src="${art(i)}"><div><h2>${esc(i.title)}</h2><p>${[years(i), resName(i.res), i.audio].filter(Boolean).map(esc).join(' · ')}</p><button class="btn main" data-play="${i.id}">Play</button></div></div></a>`).join('')}</section>${WIDE ? `<button class="fnav l" aria-label="Previous film">${pic('<path d="m15 5-7 7 7 7"/>')}</button><button class="fnav r" aria-label="Next film">${pic(ICONS.right)}</button>` : ''}</div>` : `<section class="hero" aria-label="Highlights">${h.hero.map((i, n) => `<div class="slide ${n ? '' : 'on'}"><img alt="" ${n ? 'loading="lazy"' : ''} src="/frame/${i.id}?w=1600"><div class="in"><img alt="" src="/img/${i.id}?w=640&v=${i.art}2"><div><h1>${esc(i.title)}</h1><div class="facts">${facts(i)}</div><div class="go"><a class="btn main" href="/watch/${i.id}">Play</a><a class="btn" href="/t/${i.id}">Details</a></div></div></div></div>`).join('')}
      <div class="dots">${h.hero.map((i, n) => `<button data-slide="${n}" class="${n ? '' : 'on'}" aria-label="${esc(i.title)}"><i></i></button>`).join('')}</div></section>`) + `${native ? `<div class="quick"><button class="btn" data-lucky>${pic(ICONS.dice)}Surprise me</button>${(status.servers || 1) > 1 && !kid() ? `<a class="btn" href="/servers">${pic(ICONS.lines)}${esc(status.server || '')}</a>` : ''}</div>` : ''}`
      + row('Continue watching', going, '', (i) => { const p = seen[i.id]; return { progress: Math.max(2, Math.round((p.t / p.d) * 100)), href: `/watch/${i.id}/${p.f}`, remove: true }; })
      + h.rows.map((r) => row(r.title, r.items, r.more, { cat: !r.more?.startsWith('/c/') })).join('');
  },
  // -- lists
  async c([key], p) { return listing(label(key), key, p); },
  async recent(_, p) { return listing('Recently uploaded', '', p); },
  async downloads() {
    if (!SAVES) return pages.mylist();
    const size1 = (n) => (n > 1e9 ? (n / 1e9).toFixed(2) + ' GB' : Math.round(n / 1e6) + ' MB');
    const say = { queued: 'Waiting', held: 'Waits until 1:00 at night', running: 'Downloading', paused: 'Paused', failed: 'Stopped', done: 'Downloaded' };
    const line = (d) => { const p = d.size ? Math.min(100, Math.floor((d.got / d.size) * 100)) : 0, b = (a, t, c = '') => `<button class="btn ${c}" data-dl="${a}" data-file="${d.id}">${t}</button>`;
      return `<div class="dl ${picked.has(d.id) ? 'picked' : ''}" data-row="${d.id}">${picking ? `<button class="tick" role="checkbox" aria-checked="${picked.has(d.id)}" aria-label="Select ${esc(d.name)}"></button>` : ''}<a class="pic" href="/t/${d.title}"><b></b><img alt="" src="/img/${d.title}?w=320"></a><div class="t"><h3>${esc(d.name)}</h3><p>${[d.label, d.state === 'done' ? size1(d.size) : `${size1(d.got)} of ${size1(d.size)}`, d.state === 'running' && d.speed ? size1(d.speed) + '/s' : ''].filter(Boolean).map(esc).join(' · ')}</p>
        ${d.state === 'done' ? '' : `<div class="meter"><i style="width:${p}%"></i></div>`}<p>${say[d.held ? 'held' : d.state]}${d.state === 'done' ? '' : `, ${p}%`}${d.error ? `. ${esc(d.error)}` : ''}</p>
        <div class="go">${d.state === 'done' ? b('play', 'Play', 'main') : d.held ? b('resume', 'Download now') : d.state === 'running' || d.state === 'queued' ? b('pause', 'Pause') : b('resume', 'Resume')}</div></div>${picking ? '' : `<button class="bin" data-dl="delete" data-file="${d.id}" aria-label="Delete ${esc(d.name)} ${esc(d.label)}">${TAB.bin}</button>`}</div>`; };
    const open = new Set();
    /** Episodes of one season that were downloaded together: one entry, which opens. */
    const bundle = (k, l) => { l = [...l].reverse(); const n = (f) => l.reduce((x, d) => x + f(d), 0), size = n((d) => d.size), got = n((d) => d.got), done = l.filter((d) => d.state === 'done').length, speed = n((d) => (d.state === 'running' ? d.speed : 0)), busy = l.some((d) => ['running', 'queued'].includes(d.state) && !d.held), stuck = l.some((d) => !['done', 'running', 'queued'].includes(d.state) || d.held), bad = l.find((d) => d.error)?.error, on = open.has(k), b = (a, t, c = '') => `<button class="btn ${c}" data-set="${a}" data-key="${esc(k)}">${t}</button>`;
      return `<div class="dl set0"><a class="pic" href="/t/${l[0].title}"><b></b><img alt="" src="/img/${l[0].title}?w=320"></a><div class="t"><h3>${esc(l[0].name)}</h3><p>${esc(l[0].part)}, ${done === l.length ? `${done} episodes, ${size1(size)}` : `${done} of ${l.length} episodes`}</p>
        ${done === l.length ? '' : `<div class="meter"><i style="width:${size ? Math.floor((got / size) * 100) : 0}%"></i></div><p>${size1(got)} of ${size1(size)}${speed ? `, ${size1(speed)}/s` : ''}${bad ? `. ${esc(bad)}` : ''}</p>`}
        <div class="go">${done ? b('play', 'Play', 'main') : ''}${busy ? b('pause', 'Pause') : stuck ? b('resume', 'Resume') : ''}${b('open', on ? 'Close' : 'Episodes')}</div></div><button class="bin" data-set="delete" data-key="${esc(k)}" aria-label="Delete ${esc(l[0].name)} ${esc(l[0].part)}">${TAB.bin}</button></div>${on ? `<div class="inset">${l.map(small).join('')}</div>` : ''}`; };
    const small = (d) => { const p = d.size ? Math.min(100, Math.floor((d.got / d.size) * 100)) : 0; return `<div class="ep" data-row="${d.id}"><button data-dl="${d.state === 'done' ? 'play' : d.held || !['running', 'queued'].includes(d.state) ? 'resume' : 'pause'}" data-file="${d.id}"><b>${esc(d.label)}</b><small>${d.state === 'done' ? size1(d.size) : `${say[d.held ? 'held' : d.state]}, ${p}%`}</small></button><button class="bin" data-dl="delete" data-file="${d.id}" aria-label="Delete ${esc(d.label)}">${TAB.bin}</button></div>`; };
    const key = (d) => d.title + '|' + d.part;
    const shape = (l) => { if (picking) return l.map(line).join(''); const m = new Map(); l.forEach((d) => { const k = d.part ? key(d) : d.id; m.has(k) ? m.get(k).push(d) : m.set(k, [d]); }); return [...m].map(([k, x]) => (x.length > 1 ? bundle(k, x) : line(x[0]))).join(''); };
    let last = '', show = 'all', picking = false; const picked = new Set();
    const kinds = { all: ['All', () => true], active: ['Active', (d) => !['done', 'failed'].includes(d.state)], done: ['Completed', (d) => d.state === 'done'], failed: ['Failed', (d) => d.state === 'failed'] };
    const none = { all: ['Nothing downloaded yet', 'Open a title and choose “Download”.'], active: ['Nothing is downloading', ''], done: ['No completed downloads', ''], failed: ['No failed downloads', ''] };
    const draw = (force) => { const l = JSON.parse(native.downloads()).filter((d) => !binned.has(d.id)), now = JSON.stringify(l); if (now === last && !force) return; last = now; const on = document.activeElement?.dataset, f = on?.dl && [on.dl, on.file];
      const done = l.filter(kinds.done[1]), mine = l.filter(kinds[show][1]);
      $('#dsum').textContent = `${done.length} completed · ${size1(done.reduce((n, d) => n + d.size, 0))} on this device`;
      for (const id of picked) if (!mine.some((d) => d.id === id)) picked.delete(id);
      $('#dpick').innerHTML = !mine.length ? '' : picking ? `<button class="btn" data-pick="all">${picked.size === mine.length ? 'Select none' : 'Select all'}</button><button class="btn warn" data-pick="delete" ${picked.size ? '' : 'disabled'}>Delete${picked.size ? ` (${picked.size})` : ''}</button><button class="btn" data-pick="done">Close</button>` : '<button class="btn" data-pick="start">Select</button>';
      $('#dls').innerHTML = mine.length ? shape(mine) : empty(GET, ...none[show]); if (f) ($(`[data-dl="${f[0]}"][data-file="${f[1]}"]`) || $(`[data-file="${f[1]}"]`))?.focus(); };
    after = () => { draw(); heroTimer = setInterval(() => { if (!document.hidden && !pressed) draw(); }, 1000);
      if ($('#wifi')) $('#wifi').onchange = (e) => native.setWifiOnly(e.target.checked);
      main.onclick = (e) => { const k = e.target.closest('[data-kind]'); if (k) { show = k.dataset.kind; main.querySelectorAll('[data-kind]').forEach((x) => x.classList.toggle('on', x === k)); return draw(true); }
        const p = e.target.closest('[data-pick]')?.dataset.pick, rows = [...main.querySelectorAll('[data-row]')].map((x) => x.dataset.row);
        if (p === 'start') picking = true; else if (p === 'done') { picking = false; picked.clear(); }
        else if (p === 'all') { const every = picked.size === rows.length; picked.clear(); if (!every) rows.forEach((x) => picked.add(x)); }
        else if (p === 'delete') { bin([...picked]); picking = false; picked.clear(); }
        if (p) return draw(true);
        const at = e.target.closest('[data-row]')?.dataset.row;
        if (picking && at) { e.preventDefault(); e.stopPropagation(); picked.has(at) ? picked.delete(at) : picked.add(at); return draw(true); }
        const set = e.target.closest('[data-set]'); if (set) { const k = set.dataset.key, l = JSON.parse(native.downloads()).filter((d) => key(d) === k && !binned.has(d.id)).reverse(), w = set.dataset.set;
          if (w === 'open') open.has(k) ? open.delete(k) : open.add(k); else if (w === 'delete') bin(l.map((d) => d.id));
          else if (w === 'play') { const seen = store.read('eps', {}), ready = l.filter((d) => d.state === 'done'); native.download('play', (ready.find((d) => (seen[d.id] || 0) < 95) || ready[0]).id); }
          else l.filter((d) => (w === 'pause' ? ['running', 'queued'].includes(d.state) : d.held || !['done', 'running', 'queued'].includes(d.state))).forEach((d) => native.download(w, d.id));
          draw(true); if (w === 'open' && open.has(k)) appear([[...main.querySelectorAll('[data-set=open]')].find((x) => x.dataset.key === k)?.closest('.dl').nextElementSibling]); return; }
        const b = e.target.closest('[data-dl]'); if (!b) return; const { dl, file } = b.dataset;
        if (dl === 'delete') bin([file]); else native.download(dl, file); draw(true); };
      redraw = () => $('#dls') && draw(true);
      // Holding a finger on one starts selecting, like in a gallery.
      $('#dls').oncontextmenu = (e) => { const at = e.target.closest('[data-row]')?.dataset.row; if (!at) return; e.preventDefault(); if (!picking) { picking = true; picked.add(at); draw(true); } }; };
    return `<div class="page">${shelfTabs('/downloads')}<div class="dhead"><p class="dsum" id="dsum"></p><div class="go" id="dpick"></div></div>${WEB ? '' : `<label class="switch"><span>Download on Wi-Fi only</span><input type="checkbox" id="wifi" ${native.wifiOnly() ? 'checked' : ''}></label>`}
      <div class="chips">${Object.entries(kinds).map(([k, v]) => `<button data-kind="${k}" class="${k === show ? 'on' : ''}">${v[0]}</button>`).join('')}</div><div id="dls"></div></div>`;
  },
  async history() {
    if (!native) return pages.home();
    const seen = store.read('progress', {}), ids = Object.keys(seen).sort((a, b) => seen[b].at - seen[a].at).slice(0, 200), l = ids.length ? await get('/api/cards?ids=' + ids.join()) : [];
    const when = (t) => { const d = new Date(t), day = Math.round((new Date().setHours(0, 0, 0, 0) - new Date(t).setHours(0, 0, 0, 0)) / 864e5); return day <= 0 ? 'Today' : day === 1 ? 'Yesterday' : d.toLocaleDateString('en', { day: 'numeric', month: 'long' }); };
    return `<div class="page">${shelfTabs('/history')}${l.length ? `<div class="grid">${l.map((i) => { const p = seen[i.id]; return card({ ...i, catLabel: p.done ? 'Watched' : when(p.at) }, { progress: p.done ? 100 : Math.max(2, Math.round((p.t / p.d) * 100)), remove: true }); }).join('')}</div>` : empty(TAB.clock, 'Nothing watched yet', '')}</div>`;
  },
  async settings([tab = 'player']) {
    if (!native) return pages.home();
    const v = JSON.parse(native.settings()), who = people(); if (who.kids) tab = 'profile'; const tabs = who.kids ? { profile: ['Profile', TAB.person] } : { profile: ['Profile', TAB.person], player: ['Player', TAB.play], ...(SAVES ? { downloads: ['Downloads', TAB.Downloads] } : {}), app: ['App', TAB.gear] };
    const row = (o) => { if (native.hide?.has(o[1])) return ''; const [kind, key, icon, title, text = ''] = o, on = key === 'wifi' ? v.wifi : v[key] === '1', id = 'set-' + key;
      const body = `<i class="tile">${pic(icon)}</i><span class="t"><b>${title}</b>${text ? `<small>${esc(text)}</small>` : ''}</span>`;
      return kind === 'switch' ? `<label class="set">${body}<span class="switch"><input type="checkbox" id="${id}" data-switch="${key}" ${on ? 'checked' : ''}></span></label>` : `<button class="set" data-row-act="${kind}" data-key="${key}">${body}<em>${esc(o[5] ?? '')}</em>${kind === 'plain' ? '' : '<u>›</u>'}</button>`; };
    const pick = (key, icon, title, text) => ['pick', key, icon, title, text, (PICKS[key].find((x) => x[0] === v[key]) || [0, v[key]])[1]];
    const block = (name, tone, rows, extra = '') => !rows.some((o) => !native.hide?.has(o[1])) && !extra ? '' : `<section class="sets ${tone}"><h2>${name}</h2><div>${rows.map(row).join('')}${extra}</div></section>`;
    const persons = () => `<section class="sets"><h2>${who.kids ? 'Leave the kids profile' : 'Who is watching'}</h2><div class="people">${who.all.map((x) => `<div><button class="person ${x.id === who.now ? 'on' : ''}" data-person="${x.id}"><span class="face">${face(x)}</span><b>${esc(x.name || (x.id === 'main' ? 'Main' : x.kids ? 'Kids' : 'No name'))}</b>${x.kids ? '<small>Kids</small>' : ''}</button>${!who.kids && x.id !== 'main' && x.id !== who.now ? `<button class="bin" data-unperson="${x.id}" aria-label="Remove this profile">${TAB.bin}</button>` : ''}</div>`).join('')}</div>
        ${who.kids ? '' : `<div>${[['do', 'addperson', ICONS.plus, 'Add a profile', 'Own history and watchlist'], ['do', 'addkid', ICONS.kid, 'Add a kids profile', 'Animation only, PIN to leave'], ['switch', 'kidsanime', ICONS.kid, 'Anime & Cartoon for kids too', 'Not all anime is for children'], ['do', 'pin', ICONS.lock, who.pin ? 'Change the PIN' : 'Set a PIN', '4 digits'], ...(who.pin ? [['do', 'unpin', TAB.bin.replace(/<\/?svg[^>]*>/g, ''), 'Remove the PIN', 'A kids profile can then be left without one']] : [])].map(row).join('')}</div>`}</section>`;
    const parts = { profile: () => `<section class="sets"><h2>Your avatar</h2><div class="who"><span class="face big">${face(v)}</span><b class="myname ${v.name ? '' : 'none'}">${esc(v.name || 'Your name')}</b><button class="round" id="rename" aria-label="Change your name">${pic(ICONS.pencil)}</button></div>
        <div class="faces">${Array.from({ length: FACES }, (_, i) => `<button class="face ${v.avatar === String(i) ? 'on' : ''}" data-face="${i}" aria-label="Avatar ${i + 1}">${face({ avatar: String(i) })}</button>`).join('')}</div><div>${row(['do', 'photo', ICONS.photo, 'Change photo', ''])}</div></section>${persons()}
        <section class="sets"><h2>Theme</h2><div class="themes">${Object.entries(THEMES).map(([k, t]) => `<button data-theme="${k}" class="${v.theme === k ? 'on' : ''}"><i style="background:${t[1]}"></i>${t[0]}</button>`).join('')}</div></section>`,
    player: () => block('Playback', 'a', [['switch', 'autonext', ICONS.next, 'Autoplay next episode'], ['switch', 'pip', ICONS.pip, 'Picture-in-Picture', 'Small window when you leave the app'], ['switch', 'background', ICONS.sound, 'Background play', 'Sound only, when you leave the app'],
        pick('skip', ICONS.skip, 'Skip step'), pick('audio', ICONS.note, 'Preferred audio', ''), pick('audiosync', ICONS.ears, 'Audio sync'),
        ['switch', 'boost', ICONS.sound, 'Volume above 100%', 'On: up to 150%. Off: up to 100%.'], ['switch', 'preview', ICONS.photo, 'Pictures on the seek bar', ''],
        ['switch', 'timeleft', ICONS.clock, 'Show time left', '−22:15 instead of the total length'], ['switch', 'rotlock', ICONS.turn, 'Rotation lock', '']])
      + block('Slide and tap shortcuts', 'b', [['switch', 'gbright', ICONS.sun, 'Brightness', 'Left side, slide up or down'], ['switch', 'gvolume', ICONS.sound, 'Volume', 'Right side, slide up or down'], ['switch', 'gseek', ICONS.swipe, 'Swipe to seek', 'Slide left or right'], ['switch', 'gtap', ICONS.skip, 'Double-tap to skip', 'Left side back, right side forward'], ['switch', 'ghold', ICONS.finger, 'Hold for speed', 'Press and hold to play fast'], pick('holdspeed', ICONS.speed, 'Hold speed')])
      + block('Buttons on the player', 'a', [['switch', 'bmute', ICONS.mute, 'Mute'], ['switch', 'bskip', ICONS.skip, 'Back and forward', ''], ['switch', 'baudio', ICONS.note, 'Audio language'], ['switch', 'bsubs', ICONS.text, 'Subtitles'], ['switch', 'bpip', ICONS.pip, 'Picture-in-Picture'], ['switch', 'bsleep', ICONS.moon, 'Sleep timer'], ['switch', 'blist', ICONS.lines, 'Episode list']])
      + block('Subtitles', 'c', [['switch', 'suboff', ICONS.text, 'Subtitles off by default', '']], `<div class="look"><span id="look">This is how your subtitles will look</span></div>` + [pick('subsize', ICONS.size, 'Subtitle size'), pick('subcolor', ICONS.drop, 'Text color'), pick('subpos', ICONS.updown, 'Position'), pick('subback', ICONS.text, 'Background'), pick('subedge', ICONS.size, 'Edge style')].map(row).join(''))
      + block('Reset', 'd', [['do', 'resetplayer', ICONS.reset, 'Reset player settings', 'History and downloads stay']]),
    downloads: () => { const used = JSON.parse(native.downloads()).reduce((n, d) => n + d.got, 0), free = v.free;
      return block('Downloads', 'a', [['plain', 'storage', ICONS.folder, 'Storage', `${gb(used)} used by downloads${free >= 0 ? ` · ${gb(free)} free` : ''}`]], (free >= 0 ? `<div class="meter"><i style="width:${Math.max(1, (used / (used + free || 1)) * 100)}%"></i></div>` : '')
        + [['place', 'place', ICONS.folder, 'Download location', 'For new downloads', v.places.find((p) => p.id === v.place)?.name], ['switch', 'wifi', ICONS.wifi, 'Download on Wi-Fi only', ''], ['do', 'screenoff', ICONS.battery, 'Download with screen off', '', v.screenoff ? 'On' : 'Turn on'], pick('parallel', ICONS.lines, 'Downloads at the same time'), ['switch', 'night', ICONS.moon, 'Download at night', 'Between 1:00 and 7:00'], ['switch', 'autodelete', TAB.bin.replace(/<\/?svg[^>]*>/g, ''), 'Delete after watching', ''], ...(v.autodelete === '1' ? [pick('deleteafter', ICONS.clock, 'When to delete')] : []), ['switch', 'smart', ICONS.next, 'Smart download', 'The next episode, while you watch a downloaded one'], ['switch', 'autoget', ICONS.get, 'Download new episodes', 'For series on your watchlist']].map(row).join('')); },
    app: () => (who.kids ? '' : block('Server', 'a', [['do', 'server', ICONS.lines, 'Films come from', 'Change it or add one', status.server || 'DhakaFlix']])) + block('App', 'a', [['switch', 'alerts', ICONS.bell, 'Tell me about new episodes', 'For series on your watchlist'], ['switch', 'hidewatched', ICONS.check, 'Hide what I watched', 'Search still finds it'], ['switch', 'introsound', ICONS.sound, 'Sound of the opening'], ...(v.old ? [] : [pick('glass', ICONS.drop, 'Glass effect', 'Auto picks clear, blur or off to suit this device')]), ['switch', 'lock', ICONS.lock, 'App lock', 'Asks for your fingerprint or screen lock'], ['do', 'tmdb', ICONS.star, 'Rating, story and cast', v.tmdbready ? 'From themoviedb.org' : 'With your own free key from themoviedb.org', v.tmdbset ? 'Your key' : v.tmdbready ? 'On' : 'Off'], ['do', 'backup', ICONS.get, 'Back up', 'History, watchlists and settings in one file'], ['do', 'restore', ICONS.reset, 'Restore a backup', 'Replaces what is here now'], ['do', 'clearhistory', ICONS.clock, 'Clear history', ''], ['do', 'clearpictures', ICONS.photo, 'Clear saved posters', `${gb(v.pictures)}. `], ['plain', 'version', ICONS.info, 'Zinema version', '', v.version], ...(v.safe ? [['do', 'safe', ICONS.info, 'Safe mode is on', 'Tap to go back to normal']] : [])])
      + (WEB && !native.shell ? block('Get the app', 'b', [['do', 'github', ICONS.get, 'GitHub', 'The Android app and the Windows app']]) : '') + block('Updates', 'b', [['switch', 'autoupdate', ICONS.reset, 'Check for updates automatically', ''], ['do', 'update', ICONS.get, 'Check for updates'], ...(WEB && !native.shell ? [] : [['do', 'github', ICONS.star, 'Latest version on GitHub', 'Opens the download page']])]) };
    /** Every setting with these words in its name, explanation or heading, from all four pages at once. */
    const search = (t) => {
      const words = t.toLowerCase().split(/\s+/).filter(Boolean), fits = (x) => words.every((w) => x.toLowerCase().includes(w)), d = document.createElement('template'); d.innerHTML = Object.keys(tabs).map((k) => parts[k]()).join('');
      for (const sec of d.content.querySelectorAll('.sets')) {
        const head = $('h2', sec).textContent; if (fits(head + ' ' + (head === 'Theme' ? 'color colour' : ''))) continue;
        sec.querySelectorAll('.set').forEach((x) => { if (!fits(`${$('b', x).textContent} ${$('small', x)?.textContent || ''} ${head} ${ALSO[x.dataset.key || $('input', x)?.dataset.switch] || ''}`)) x.remove(); });
        sec.querySelectorAll('.look,.meter,.who,.faces,.people,.themes').forEach((x) => x.remove()); sec.querySelectorAll(':scope>div').forEach((x) => { if (!$('.set', x)) x.remove(); }); if (!$('.set', sec)) sec.remove();
      }
      return d.innerHTML.trim() || `<p class="note none">No setting is called “${esc(t)}”.</p>`;
    };
    const body = () => (setWords.trim() && !who.kids ? search(setWords) : parts[tab] ? parts[tab]() : parts.app());
    after = () => {
      const bind = () => { clearInterval(heroTimer);
      const look = $('#look'); if (look) { look.style.cssText = `font-size:${17 * v.subsize / 100}px;color:#${v.subcolor};bottom:${[12, 26, 46][v.subpos] ?? 12}px;background:${['none', '#0000008c', '#000'][v.subback] ?? 'none'};text-shadow:${{ shadow: '2px 2px 3px #000,0 0 2px #000', outline: '1.5px 0 #000,-1.5px 0 #000,0 1.5px #000,0 -1.5px #000', none: 'none' }[v.subedge]}`; }
      const up = $('[data-key=update]'); if (up) {
        const draw = () => { const u = JSON.parse(native.update()), words = { none: ['You have the newest version', 'Check again'], checking: ['Looking for a new version…', ''], available: [`Version ${u.name} is ready${u.size ? ', ' + gb(u.size) : ''}`, 'Update'], loading: [`Downloading, ${u.progress}%`, ''], ready: ['Downloaded. Android asks before it installs.', 'Install'], failed: [u.error, 'Try again'] }[u.state] || ['', 'Check now'];
          $('b', up).textContent = u.state === 'available' || u.state === 'ready' ? 'New version' : 'Check for updates'; let s = $('small', up); if (!s) { s = document.createElement('small'); $('.t', up).append(s); } s.textContent = words[0]; $('em', up).textContent = words[1]; };
        draw(); heroTimer = setInterval(draw, 700);
      }
      if ($('#rename')) $('#rename').onclick = () => rename(v.name, (n) => { native.set('name', n); dress(); again(); });
      };
      const again = () => { const y = scrollY; render(y); }; bind();
      const box = $('#setq'); if (box) { box.oninput = () => { setWords = box.value; $('#setbody').innerHTML = body(); $('.tabs', main).hidden = !!setWords.trim(); bind(); }; box.closest('form').onsubmit = (e) => { e.preventDefault(); box.blur(); }; }
      main.onchange = (e) => { const k = e.target.dataset.switch; if (k === 'wifi') native.setWifiOnly(e.target.checked); else if (k) native.set(k, e.target.checked ? '1' : '0'); if (k === 'smart' && e.target.checked) aboutSmart(); if (k === 'autodelete') { const me = run; setTimeout(() => { if (me === run && !shutSheet) again(); }, 200); } };
      main.onclick = (e) => {
        const per = e.target.closest('[data-person]')?.dataset.person, un = e.target.closest('[data-unperson]')?.dataset.unperson;
        if (per) { if (per !== who.now) switchTo(per); return; }
        if (un) return sheet('Remove this profile and its history?', [['yes', 'Yes, remove'], ['no', 'Cancel']], '', (x) => { if (x === 'yes') { say(native.person('remove', un, '') || 'Profile removed'); again(); } });
        const f = e.target.closest('[data-face]'), t = e.target.closest('[data-theme]'), b = e.target.closest('[data-row-act]');
        if (f) { native.set('avatar', f.dataset.face); dress(); return again(); }
        if (t) { native.set('theme', t.dataset.theme); dress(); return again(); }
        if (!b || b.dataset.rowAct === 'plain') return; const { rowAct, key } = b.dataset, title = $('b', b).textContent;
        if (rowAct === 'pick') return sheet(title, PICKS[key].some((x) => x[0] === v[key]) ? PICKS[key] : [[v[key], v[key]], ...PICKS[key]], v[key], (x) => { native.set(key, x); if (key === 'glass') { try { localStorage.removeItem('porda.lag'); } catch {} dress(); } again(); });
        if (rowAct === 'place') return sheet(title, [...v.places.map((p) => [p.id, p.name, p.free >= 0 ? gb(p.free) + ' free' : '']), ['new', 'Pick a folder…', 'Files there also show in other apps, and stay when this app is removed']], v.place, (x) => { if (x === 'new') native.act('folder'); else { native.set('place', x); again(); } });
        if (key === 'server') return nav('/servers');
        if (key === 'github') { const u = 'https://github.com/chirodurdom-svg/zinema/releases/latest'; return void (WEB ? window.open(u, '_blank', 'noopener') : location.assign(u)); }   // in the app the phone's browser takes it
        if (key === 'pin') return newPin(again);
        if (key === 'unpin') return sheet('Remove the PIN?', [['yes', 'Yes, remove it'], ['no', 'Cancel']], '', (x) => { if (x === 'yes') { say(native.person('unpin', '', '') || 'PIN removed'); again(); } });
        if (key === 'addperson') return prompt1('Name of the new profile', {}, (n) => { say(native.person('add', '0', n) || 'Profile added'); again(); });
        if (key === 'addkid') { const add = () => prompt1('Name of the child', {}, (n) => { say(native.person('add', '1', n) || 'Kids profile added'); again(); }); return who.pin ? add() : newPin(add); }
        if (key === 'tmdb') return prompt1('TMDB key', { max: 600, note: `Make a free account on themoviedb.org, open Settings, API, and paste the API key here. It stays on this phone. ${v.tmdbready ? 'Leave it empty to use the one that comes with the app.' : 'Leave it empty to switch this off.'}` }, (k) => { say('Checking…'); setTimeout(() => { say(native.tmdb(k) || (k || v.tmdbready ? 'Ratings are on' : 'Ratings are off')); again(); }, 50); });
        if (key === 'restore') return sheet('Replace history, watchlists and profiles?', [['yes', 'Yes, choose the file'], ['no', 'Cancel']], '', (x) => { if (x === 'yes') native.act('restore'); });
        if (['resetplayer', 'clearhistory'].includes(key)) return sheet(title + '?', [['yes', key === 'clearhistory' ? 'Yes, clear it' : 'Yes, reset'], ['no', 'Cancel']], '', (x) => { if (x === 'yes') { native.act(key); again(); say('Done'); } });
        native.act(key); if (key === 'update') return; if (key === 'sync') say('Looking for new uploads'); if (key === 'clearpictures') { say('Posters cleared'); again(); }
      };
    };
    return `<div class="page"><header class="sethead"><a class="round" href="/" aria-label="Back">${pic('<path d="m14.500 6-6 6 6 6"/>'.replace('500', '5'))}</a><h1>Settings</h1></header>${who.kids ? '' : `<form class="setfind" role="search">${pic('<circle cx="10.5" cy="10.5" r="6.5"/><path d="m15.5 15.5 5 5"/>')}<input id="setq" type="search" autocomplete="off" spellcheck="false" enterkeyhint="search" placeholder="Search settings" aria-label="Search settings" value="${esc(setWords)}"></form>`}<nav class="tabs four ${SAVES ? '' : 'three'}" aria-label="Settings" ${setWords.trim() ? 'hidden' : ''}>${Object.entries(tabs).map(([k, [t, i]]) => `<a href="/settings/${k}" data-swap class="${k === tab ? 'on' : ''}">${i}${t}</a>`).join('')}</nav><div id="setbody">${body()}</div><p class="ver">${brand()} ${esc(v.version)}</p></div>`;
  },
  // -- where the films come from
  async servers() {
    if (kid()) return pages.home(); const { servers: l } = await get('/api/servers'); known = l; const now = native.src?.() || (WEB ? 'main' : l.find((s) => s.now)?.id);
    after = () => { main.onclick = async (e) => {
      if (e.target.closest('#addserver')) return addServer(); if (e.target.closest('#again')) return render(scrollY);
      const r = e.target.closest('[data-unserver]')?.dataset.unserver; if (r) { const s = l.find((x) => x.id === r); return sheet(`Remove ${s.name}?`, [['yes', 'Yes, remove'], ['no', 'Cancel']], '', async (x) => { if (x !== 'yes') return; const m = await server('remove', r); say(m || 'Server removed'); if (!m && r !== now) render(scrollY); }); }
      const u = e.target.closest('[data-server]')?.dataset.server; if (u && u !== now) server('use', u); }; };
    return `<div class="page"><header class="sethead"><a class="round" href="/settings/app" aria-label="Back">${pic('<path d="m14.5 6-6 6 6 6"/>')}</a><h1>Server</h1></header><section class="sets"><div>${l.map((s) => serverRow(s, now, true)).join('')}</div></section><div class="go"><button class="btn" id="addserver">${pic(ICONS.plus)}Add server</button><button class="btn" id="again">${pic(ICONS.reset)}Check again</button></div></div>`;
  },
  // -- every genre, and one of them
  async genre([id], p) { const g = GENRES.find((x) => x[0] === +id); if (!g || !native) return pages.home(); const n = new URLSearchParams(p); n.set('g', id); return listing(g[1], '', n); },
  async g([name]) {
    if (native && (name === 'Genre' || name === 'Others')) {
      const d = await get('/api/genres'), tile = (x, u) => `<a class="gtile" href="${u}">${x.art ? `<img alt="" loading="lazy" decoding="async" src="/img/${x.art}?w=640">` : ''}<b>${esc(x.name)}</b><small>${x.count.toLocaleString('en')}</small></a>`;
      return `<div class="page"><header><h1>Genre</h1></header>${d.genres.length ? `<div class="tiles">${d.genres.map((x) => tile(x, '/genre/' + x.id)).join('')}</div>` : ''}${d.more.length ? `<h2 class="tmore">More</h2><div class="tiles">${d.more.map((x) => tile(x, '/c/' + x.cat)).join('')}</div>` : ''}</div>`;
    }
    const keys = group(name).map((c) => c.key), h = await get('/api/home');
    return `<div class="page slim"><h1>${esc(name)}</h1></div>${h.rows.filter((r) => keys.includes(r.key)).sort((a, b) => keys.indexOf(a.key) - keys.indexOf(b.key)).map((r) => row(r.title, r.items, r.more, { cat: false })).join('')}`;
  },
  async mylist() {
    const ids = store.read('list', []), items = ids.length ? await get('/api/cards?ids=' + ids.join()) : [];
    return `<div class="page">${native.shell ? '<header><h1>Watchlist</h1></header>' : native ? shelfTabs('/mylist') : '<header><h1>My list</h1></header>'}${items.length ? `<div class="grid">${items.map((i) => card(i)).join('')}</div>` : native ? empty(TAB.heart, 'Your watchlist is empty', 'Open a title and choose “Add to watchlist”.') : '<p class="note">Nothing here yet. Open a title and choose “Add to my list”.</p>'}</div>`;
  },
  async search(_, p) {
    const text = p.get('q') || '', c = p.get('c') || '';
    if (!text.trim()) return c ? pages.c([c], new URLSearchParams()) : pages.home();
    const r = await get(`/api/search?limit=180&q=${encodeURIComponent(text)}${c ? '&cat=' + c : ''}${chosen(p)}`), where = c ? ` in ${esc(label(c))}` : '';
    const all = c ? `<button data-everywhere>Search all sections</button>` : '';
    const cards = (l) => blocks(l, (i) => card(i, { cat: !c }));
    if (native) after = () => { main.onclick = (e) => { if (e.target.closest('[data-filter]')) filterSheet(null, p); }; };
    if (!r.total) return `<div class="page">${native && chosen(p) ? tools(p) : ''}<header><h1>No match${where}</h1></header><p class="note">Nothing is called “${esc(text)}”. ${all || 'Try fewer words, or another spelling.'}</p></div>`;
    return `<div class="page"><header><h1>${esc(r.fixed || text)}</h1><span class="count">${r.total.toLocaleString('en')} found${where}</span></header>${r.fixed ? `<p class="note">Nothing is called “${esc(text)}”, so these match “${esc(r.fixed)}”.</p>` : ''}${native ? tools(p) : ''}${cards(r.items)}${all ? `<p class="note" style="margin-top:28px">${all}</p>` : ''}</div>`;
  },
  async t([id]) {
    const d = await get('/api/item?id=' + id), p = store.read('progress', {})[id], mine = store.read('list', []).includes(id), eps = store.read('eps', {});
    const all = d.groups.flatMap((g) => g.files), many = all.length > 1; const GETS = !d.noload; let cur = Math.max(0, d.groups.findIndex((g) => g.files.some((f) => f.id === p?.f)));
    const resume = p && !p.done && all.find((f) => f.id === p.f);
    const files = (g) => g.files.map((f, n) => `<a class="file" href="/watch/${id}/${f.id}"><span class="n">${d.show ? f.ep ?? n + 1 : n + 1}</span><span class="t">${esc(f.label)}${eps[f.id] ? `<i style="--p:${eps[f.id]}%"></i>` : ''}</span><span class="s z">${resName(f.res)}</span><span class="s">${size(f.size)}</span><button class="get" data-get="${f.id}" data-of="${id}" aria-label="Download ${esc(f.label)}" title="Download">${GET}</button></a>`).join('');
    const several = native && many;
    // In the app: one box for each episode, two beside each other when the names are short.
    const boxes = (g) => { const l = g.files.map((f, n) => { const m = /^(Season \S+) (Episode .+)$/.exec(f.label); return { f, small: m ? m[1] : d.show ? '' : `File ${n + 1}`, name: m ? m[2] : f.label }; });
      return `<div class="eps ${l.some((x) => x.name.length > 26) ? 'long' : ''}">${l.map(({ f, small, name }) => `<a class="epi" href="/watch/${id}/${f.id}">${small ? `<small>${esc(small)}</small>` : ''}<b>${esc(name)}</b><span>${[resName(f.res), size(f.size)].filter(Boolean).join(' · ')}</span>${eps[f.id] ? `<i style="--p:${eps[f.id]}%"></i>` : ''}${GETS ? `<button class="get" data-get="${f.id}" data-of="${id}" aria-label="Download ${esc(f.label)}">${GET}</button>` : ''}</a>`).join('')}</div>`; };
    const list = native ? boxes : files;
    after = () => { if (native) about(id); main.onclick = (e) => {
      if (e.target.closest('#season')) {
        const line = (g) => `${g.files.length} ${d.show ? g.files.length === 1 ? 'episode' : 'episodes' : 'files'}, ${gb(g.files.reduce((n, f) => n + f.size, 0))}`, take = (l) => { const m = native.season(id, l.map((f) => f.id).join()); say(m.startsWith('+') ? (SAVES ? `${m.slice(1)} added to Downloads` : `${m.slice(1)} downloads started`) : m, SAVES ? 'Open' : '', () => nav('/downloads')); };
        return sheet('Download', [...d.groups.map((g, n) => [String(n), g.name || (d.show ? 'All episodes' : 'All files'), line(g)]), ...(d.groups.length > 1 ? [['all', 'Everything', line({ files: all })]] : [])], '', (x) => take(x === 'all' ? all : d.groups[+x].files));
      }
      const w = e.target.closest('[data-seen]'); if (w) { const l = store.read('watched', []), on = isSeen(id); if (on) { store.write('watched', l.filter((x) => x !== id)); if (store.read('progress', {})[id]?.done) native.forget(id); } else store.write('watched', [id, ...l]); if (!w.matches('.act')) w.lastChild.textContent = on ? 'Mark as watched' : 'Watched'; w.setAttribute('aria-pressed', !on); w.classList.toggle('ticked', !on); return; }
      const b = e.target.closest('[data-group]'); if (!b) return; cur = +b.dataset.group; $('.chips .on', main)?.classList.remove('on'); b.classList.add('on'); $('#files').innerHTML = list(d.groups[cur]); appear([$('#files')]); }; };
    const act = (icon, text, attrs, on) => `<button class="act ${on ? 'ticked' : ''}" aria-pressed="${!!on}" ${attrs}><i>${icon}</i><span>${text}</span></button>`;
    if (native) ambient(id);
    return (native ? `<section class="film"><img class="art" alt="" src="${art(d)}"><div class="in"><h1>${esc(d.title)}</h1><div class="facts">${facts({ ...d, seasons: d.show ? d.groups.length : 0 })}<a href="/c/${d.cat}">${esc(d.catLabel)}</a></div>
      <a class="btn main" href="/watch/${id}${resume ? '/' + p.f : ''}">${resume ? `Resume${d.show ? ' ' + esc(short(resume)) : ''} at ${clock(p.t)}` : 'Play'}</a>
      <div class="acts">${act(TAB.heart, 'Watchlist', `data-mine="${id}"`, mine)}${act(pic(ICONS.check), 'Watched', 'data-seen', isSeen(id))}${!GETS ? '' : several ? act(GET, `Download<small>${d.show ? 'Choose a season' : 'Choose a file'}</small>`, 'id="season"') : act(GET, `Download<small>${size(all[0].size)}</small>`, `data-get="${all[0].id}" data-of="${id}"`)}</div></div></section>` : `<section class="head"><img class="bg" alt="" src="/frame/${id}?w=1600&soft=1"><div class="in"><div class="pic">${picture(d, 640)}</div><div><h1>${esc(d.title)}</h1><div class="facts">${facts({ ...d, seasons: d.show ? d.groups.length : 0 })}<a href="/c/${d.cat}">${esc(d.catLabel)}</a></div>
      <div class="go"><a class="btn main" href="/watch/${id}${resume ? '/' + p.f : ''}">${resume ? `Resume${d.show ? ' ' + esc(short(resume)) : ''} at ${clock(p.t)}` : 'Play'}</a><button class="btn" data-mine="${id}">${mine ? `Remove from ${MINE}` : `Add to ${MINE}`}</button>${native ? `<button class="btn ${isSeen(id) ? 'ticked' : ''}" data-seen>${pic(ICONS.check)}<span>${isSeen(id) ? 'Watched' : 'Mark as watched'}</span></button>` : ''}${several ? '<button class="btn" id="season">Download</button>' : ''}${many ? '' : `<button class="btn" data-get="${all[0].id}" data-of="${id}">Download (${size(all[0].size)})</button>`}</div></div></div></section>`) + `
      <section class="about" id="about" hidden></section>
      ${many ? `<section class="files">${d.groups.length > 1 ? `<div class="chips">${d.groups.map((g, n) => `<button data-group="${n}" class="${n === cur ? 'on' : ''}">${esc(g.name || 'Main')}</button>`).join('')}</div>` : `<h2>${d.show ? 'Episodes' : 'Versions and parts'}</h2>`}<div id="files">${list(d.groups[cur])}</div></section>` : ''}
      ${row('Also available as', d.also)}${row(d.sub ? `More from ${d.sub}` : 'More like this', d.like, '', { cat: false })}`;
  },
};
const GET = '<svg viewBox="0 0 24 24" aria-hidden="true"><path d="M12 4v11m-5-4.5 5 5 5-5M5 20h14"/></svg>';
const pic = (d) => `<svg viewBox="0 0 24 24" aria-hidden="true">${d}</svg>`;
const TAB = {
  Home: pic('<path d="M4 11 12 4l8 7v9h-5v-6H9v6H4z"/>'), Movies: pic('<rect x="3" y="4" width="18" height="16" rx="2"/><path d="M7 4v16M17 4v16M3 9h4M3 15h4M17 9h4M17 15h4"/>'),
  Series: pic('<rect x="3" y="4" width="18" height="13" rx="2"/><path d="M8 21h8M10.5 8v5l4-2.500z"/>'.replace('2.500', '2.5')), Animation: pic('<circle cx="12" cy="12" r="8.500"/><path d="M8.500 14.500a4.500 4.500 0 0 0 7 0M9 9.500v.500M15 9.500v.500"/>'.replace(/500/g, '5')),
  Watchlist: pic('<path d="M12 20S4 15 4 9.2A4.2 4.2 0 0 1 12 7a4.2 4.2 0 0 1 8 2.2C20 15 12 20 12 20z"/>'),
  Genre: pic('<rect x="4" y="4" width="6.5" height="6.5" rx="1.5"/><rect x="13.5" y="4" width="6.5" height="6.5" rx="1.5"/><rect x="4" y="13.5" width="6.5" height="6.5" rx="1.5"/><rect x="13.5" y="13.5" width="6.5" height="6.5" rx="1.5"/>'), Downloads: pic('<path d="M12 3v11M7.5 10 12 14.500 16.500 10M4 15v5h16v-5"/>'.replace(/\.500/g, '.5')),
  bin: pic('<path d="M4 7h16M9 7V4h6v3M6 7l1 13h10l1-13M10 11v5M14 11v5"/>'),
  clock: pic('<circle cx="12" cy="12" r="8.5"/><path d="M12 7v5l3.5 2"/>'), heart: pic('<path d="M12 20S4 15 4 9.200A4.200 4.200 0 0 1 12 7a4.200 4.200 0 0 1 8 2.200C20 15 12 20 12 20z"/>'.replace(/200/g, '2')),
};
Object.assign(TAB, { person: pic('<circle cx="12" cy="8" r="4"/><path d="M4 20c1-4 4-6 8-6s7 2 8 6"/>'), play: pic('<path d="M8 5v14l11-7z"/>'), gear: pic('<circle cx="12" cy="12" r="3"/><path d="M12 3v3M12 18v3M3 12h3M18 12h3M5.6 5.6l2.100 2.100M16.300 16.300l2.100 2.100M18.400 5.600l-2.100 2.100M7.700 16.300l-2.100 2.100"/>'.replace(/(\.\d)00/g, '$1')) });
const ICONS = { right: '<path d="m9 5 7 7-7 7"/>', next: '<path d="M6 5v14l9-7zM18 5v14"/>', pip: '<rect x="3" y="5" width="18" height="14" rx="2"/><path d="M12 12h6v4h-6z"/>', sound: '<path d="M4 9v6h4l5 4V5L8 9zM17 9a4 4 0 0 1 0 6"/>', fit: '<rect x="3" y="5" width="18" height="14" rx="2"/><path d="M7 12V9h3M17 12v3h-3"/>', speed: '<path d="M5 18a9 9 0 1 1 14 0M12 14l4-5"/>', skip: '<path d="M19 12a7 7 0 1 1-3-5.700M16 3v4h-4"/>'.replace('700', '7'),
  note: '<circle cx="8" cy="17" r="3"/><path d="M11 17V5l7-1v4"/>', ears: '<path d="M4 14v-2a8 8 0 0 1 16 0v2M4 14h3v5H4zM17 14h3v5h-3z"/>', clock: '<circle cx="12" cy="12" r="8"/><path d="M12 8v4l3 2"/>', turn: '<rect x="7" y="3" width="10" height="18" rx="2"/><path d="M11 18h2"/>', sun: '<circle cx="12" cy="12" r="4"/><path d="M12 3v2M12 19v2M3 12h2M19 12h2M6 6l1 1M17 17l1 1M18 6l-1 1M7 17l-1 1"/>',
  swipe: '<path d="M4 9h15l-3-3M20 15H5l3 3"/>', finger: '<path d="M9 13V6a1.500 1.500 0 0 1 3 0v5l5 1c1 .300 2 1 2 3l-1 6h-7l-4-6z"/>'.replace(/(\.\d)00/g, '$1'), zoom: '<path d="M14 4h6v6M10 20H4v-6M20 4l-7 7M4 20l7-7"/>', text: '<rect x="3" y="5" width="18" height="14" rx="2"/><path d="M7 12h4M13 12h4M7 15h7"/>', size: '<path d="M3 7h10M8 7v11M14 12h7M17.500 12v6"/>'.replace('500', '5'), drop: '<path d="M12 3c4 5 6 7 6 10a6 6 0 0 1-12 0c0-3 2-5 6-10z"/>',
  updown: '<path d="M12 4v16M8 8l4-4 4 4M8 16l4 4 4-4"/>', reset: '<path d="M5 12a7 7 0 1 0 3-5.700M8 3v4h4"/>'.replace('700', '7'), folder: '<path d="M3 6h6l2 2h10v11H3z"/>', wifi: '<path d="M3 9a13 13 0 0 1 18 0M6 13a8 8 0 0 1 12 0M9.500 16.500a4 4 0 0 1 5 0M12 20h.010"/>'.replace(/500/g, '5'), battery: '<rect x="7" y="5" width="10" height="16" rx="2"/><path d="M10 5V3h4v2M10 12h4M12 10v4"/>', lines: '<rect x="4" y="5" width="16" height="5" rx="1"/><rect x="4" y="14" width="16" height="5" rx="1"/><path d="M7 7.500h2M7 16.500h2"/>'.replace(/500/g, '5'),
  dice: '<rect x="4" y="4" width="16" height="16" rx="3"/><path d="M8.5 8.5h.01M15.5 8.5h.01M12 12h.01M8.5 15.5h.01M15.5 15.5h.01"/>', funnel: '<path d="M4 5h16l-6 8v6l-4-2v-4z"/>', check: '<path fill="currentColor" stroke="none" d="M9 16.170 4.830 12l-1.420 1.410L9 19 21 7l-1.410-1.410z"/>', star: '<path d="m12 4 2.4 5.2 5.6.6-4.200 3.800 1.200 5.600-5-2.900-5 2.900 1.200-5.600L4 9.800l5.600-.600z"/>'.replace(/(\.\d)00/g, '$1'), moon: '<path d="M19 14.500A8 8 0 0 1 9.500 5a8 8 0 1 0 9.500 9.500z"/>'.replace(/500/g, '5'), bell: '<path d="M6 17V11a6 6 0 0 1 12 0v6l1.500 1h-15zM10 21h4"/>'.replace('500', '5'), plus: '<path d="M12 5v14M5 12h14"/>', kid: '<circle cx="12" cy="12" r="8"/><path d="M9 10h.01M15 10h.01M8.500 14a4.500 4.500 0 0 0 7 0"/>'.replace(/500/g, '5'), mic: '<rect x="9" y="3" width="6" height="11" rx="3"/><path d="M5 11a7 7 0 0 0 14 0M12 18v3"/>',
  lock: '<rect x="5" y="11" width="14" height="9" rx="2"/><path d="M8 11V8a4 4 0 0 1 8 0v3"/>', mute: '<path d="M4 9v6h4l5 4V5L8 9zM16 10l5 5M21 10l-5 5"/>',
  pencil: '<path d="M4 20h4L19 9l-4-4L4 16zM13 7l4 4"/>', get: '<path d="M12 4v11M7 10.5l5 5 5-5M5 20h14"/>', photo: '<path d="M4 7h4l2-2h4l2 2h4v12H4z"/><circle cx="12" cy="13" r="3"/>', info: '<circle cx="12" cy="12" r="8"/><path d="M12 11v5M12 8v.010"/>' };
/** What is typed in the search of the settings; other words people use for some of them. */
let setWords = '';
const ALSO = { autodelete: 'remove', deleteafter: 'remove', lock: 'fingerprint password security', pip: 'floating popup', bpip: 'floating popup', gseek: 'gesture', gtap: 'gesture forward', gbright: 'gesture', gvolume: 'gesture', introsound: 'intro music', place: 'folder sd card storage', connections: 'fast', alerts: 'notification', autoget: 'auto', backup: 'export', restore: 'import', tmdb: 'imdb cast', subcolor: 'colour', screenoff: 'battery background', wifi: 'mobile data' };
/** The servers, on the phone and on the website alike. */
let known = [];
const serverRow = (s, now, bin) => `<div class="srv ${s.id === now ? 'now' : ''}"><button data-server="${s.id}" ${s.on || s.id === now ? '' : 'disabled'}><i class="lamp ${s.on ? 'lit' : ''}"></i><span><b>${esc(s.name)}</b><small>${s.on ? 'Available' : 'Not available on this Wi-Fi'}${s.url ? ` · ${esc(s.url.replace(/^https?:\/\//, '').replace(/\/emby$/, ''))}` : ''}${s.user ? ` · ${esc(s.user)}` : ''}</small></span>${s.id === now ? `<em>${pic(ICONS.check)}</em>` : ''}</button>${bin && !s.fixed ? `<button class="bin" data-unserver="${s.id}" aria-label="Remove ${esc(s.name)}">${TAB.bin}</button>` : ''}</div>`;
/** @return what went wrong, or empty; the pages start again when the server in use changes */
const server = async (what, id) => { try { return (await native.server(what, id)) || ''; } catch (e) { return e.message; } };
const tryServer = (url, user, pass) => WEB ? native.serverTry(url, user, pass) : new Promise((ok) => { addEventListener('servertry', (e) => ok(JSON.parse(e.detail)), { once: true }); native.serverTry(url, user, pass); });
function addServer() {
  const o = over('sheet', `<form role="dialog" aria-modal="true" aria-label="Add server"><h2>Add server</h2><p class="note">The address of an Emby or Jellyfin server you may use.</p><input name="url" autocomplete="off" autocapitalize="off" spellcheck="false" inputmode="url" placeholder="Address, like 192.168.1.5:8096" aria-label="Address"><input name="user" autocomplete="off" autocapitalize="off" spellcheck="false" placeholder="User name, if it asks for one" aria-label="User name"><input name="pass" type="password" autocomplete="off" placeholder="Password, if there is one" aria-label="Password"><p class="srvsay" role="status"></p><div class="go"><button class="btn" type="button" data-no>Cancel</button><button class="btn save">Check</button></div></form>`), f = $('form', o.d), b = $('.save', o.d), t = $('.srvsay', o.d); let found = null;
  f.url.focus(); o.d.onclick = (e) => { if (e.target.closest('[data-no]')) o.close(); }; f.oninput = () => { found = null; t.textContent = ''; b.textContent = 'Check'; };
  f.onsubmit = async (e) => {
    e.preventDefault(); if (b.disabled) return; if (found) { b.disabled = true; const m = await server('save', found.key || ''); if (m) { t.textContent = m; b.disabled = false; } return; } if (!f.url.value.trim()) return f.url.focus();
    b.disabled = true; t.className = 'srvsay'; t.textContent = 'Looking…'; let r; try { r = await tryServer(f.url.value, f.user.value, f.pass.value); } catch { r = { error: 'That did not work. Try again.' }; } if (!o.d.isConnected) return; b.disabled = false;
    if (r.error) { t.className = 'srvsay bad'; t.textContent = r.error; return; } found = r; t.className = 'srvsay good'; t.textContent = `${r.name}: ${r.count.toLocaleString('en')} ${r.count === 1 ? 'title' : 'titles'} found, as ${r.user}.${r.downloads ? '' : ' It does not allow downloads.'}`; b.textContent = r.known ? 'Save again' : 'Save';
  };
}
/** Which server: asked at the very first start, and later only when the one in use is out of reach and another one answers. Otherwise it is changed in Settings. */
let asked = false;
const chose = () => { try { localStorage.setItem('porda.chosen', '1'); } catch {} };
async function chooser() {
  if (asked || kid() || document.hidden) return; let first = false; try { first = !localStorage.getItem('porda.chosen'); } catch {}
  if (first && ((status.servers || 1) > 1 || Object.keys(store.read('progress', {})).length)) { first = false; chose(); }   // not new here
  if (!first && (status.servers || 1) < 2) return; if (closePlayer || shutSheet) return void (first && setTimeout(chooser, 5000));
  let l; try { l = (await get('/api/servers')).servers; } catch { return; } const now = native.src?.() || (WEB ? 'main' : l.find((s) => s.now)?.id), me = l.find((s) => s.id === now);
  if (asked || shutSheet || closePlayer || (!first && ((me && me.on) || !l.some((s) => s.on)))) return;
  asked = true; const o = over('sheet mid', `<div role="dialog" aria-modal="true" aria-label="Choose a server"><button class="cross" aria-label="Close">${pic('<path d="M6 6l12 12M18 6 6 18"/>')}</button><h2>Choose a server</h2><p>${first ? 'Your films come from here. You can change it in Settings, App.' : `${esc(me?.name || 'The last one')} does not answer on this Wi-Fi.`}</p><div class="srvs">${l.map((s) => serverRow(s, '', false)).join('')}</div>${first ? `<div class="go"><button class="btn" data-more>${pic(ICONS.plus)}Add server</button></div>` : ''}</div>`);
  $('.cross', o.d).onclick = () => { chose(); o.close(); };
  o.d.addEventListener('click', (e) => { if (e.target.closest('[data-more]')) { chose(); return o.close(addServer); } const u = e.target.closest('[data-server]:not(:disabled)')?.dataset.server; if (!u) return; chose(); if (u === now) o.close(); else server('use', u); });
}
const PICKS = {
  fit: [['0', 'Best fit'], ['1', 'Fit screen'], ['2', 'Fill'], ['3', '16:9'], ['4', 'Center']], speed: ['0.5', '0.75', '1', '1.25', '1.5', '2'].map((x) => [x, x + '×']), skip: ['5', '10', '15', '30'].map((x) => [x, x + ' sec']), holdspeed: ['1.5', '2', '3'].map((x) => [x, x + '×']),
  audio: [['', 'Auto'], ...['Hindi', 'English', 'Bengali', 'Tamil', 'Telugu', 'Malayalam', 'Kannada', 'Korean', 'Japanese', 'Chinese', 'Spanish', 'French', 'Turkish'].map((x) => [x, x])], audiosync: [-500, -250, -100, 0, 100, 250, 500].map((x) => [String(x), x ? `${Math.abs(x) / 1000} s ${x > 0 ? 'later' : 'earlier'}` : 'In sync']),
  subsize: [['75', 'Small'], ['100', 'Normal'], ['133', 'Large'], ['175', 'Very large']], subcolor: [['FFFFFF', 'White'], ['FFE14D', 'Yellow'], ['7CF5FF', 'Light blue'], ['8DF59B', 'Green']], subpos: [['0', 'Normal'], ['1', 'Higher'], ['2', 'Highest']], subback: [['0', 'None'], ['1', 'Half dark'], ['2', 'Black']], subedge: [['shadow', 'Shadow'], ['outline', 'Outline'], ['none', 'None']],
  deleteafter: [['0', 'Instantly'], ['1', 'After 1 hour'], ['6', 'After 6 hours'], ['12', 'After 12 hours'], ['24', 'After 1 day'], ['72', 'After 3 days'], ['168', 'After 7 days']],
  glass: [['auto', 'Auto'], ['full', 'Clear glass'], ['frost', 'Blur glass'], ['light', 'Off']],
  parallel: ['1', '2', '3', '4', '5'].map((x) => [x, x]),
};
// name, accent, text on the accent, ground, raised, raised more, lines
const THEMES = { light: ['Blue', '#64b5ff', '#06182b', '#0c0f14', '#161b23', '#212834', '#2b3340'], amber: ['Amber', '#f4b63f', '#1b1303', '#0c0f14', '#161b23', '#212834', '#2b3340'], red: ['Red', '#f2656c', '#240507', '#140c0e', '#22161a', '#302026', '#3f2a31'], blue: ['Navy', '#7f9dff', '#081235', '#0b0f1b', '#151b2c', '#1f2840', '#2b3653'], green: ['Emerald', '#3fc992', '#03190f', '#0a1310', '#14211c', '#1d2f28', '#294037'], graphite: ['Graphite', '#c9ced8', '#15181d', '#0f1012', '#1a1c20', '#26292e', '#34383f'] };
const face = (v) => (v.avatar.startsWith('photo') ? `<img alt="" src="${WEB ? native.face(v.id) : `/avatar?who=${v.id || ''}&v=${v.avatar}`}">` : character(+v.avatar || 0));
/** The name with its red Z, wherever it is written. */
const brand = () => { const n = status.name || 'Zinema'; return `<span class="brand"><i>${esc(n[0])}</i>${esc(n.slice(1))}</span>`; };
const gb = (n) => (n >= 1e9 ? (n / 1e9).toFixed(1) + ' GB' : Math.round(n / 1e6) + ' MB');
// How much glass a device gets with Auto: 0 clear, 1 blur, 2 none. What it has decides first; if it then cannot keep up, it steps down.
const lagged = () => { try { return Math.min(2, +localStorage.getItem('porda.lag') || 0); } catch { return 0; } };
const fits = () => { const mem = navigator.deviceMemory || 8, cores = navigator.hardwareConcurrency || 8; return mem < 4 || cores < 4 ? 2 : (mem < 8 && cores < 8) || cores < 6 ? 1 : 0; };
const glassLevel = (v) => (v.old || v.glass === 'light' ? 2 : v.glass === 'full' ? 0 : v.glass === 'frost' ? 1 : Math.max(fits(), lagged()));
/** Three scrolls in which a third of the pictures came late take Auto one step down. */
let strikes = 0, timing = 0, moves = 0;
addEventListener('scroll', () => {
  moves++; if (timing || closePlayer || document.hidden || document.body.classList.contains('lite') || JSON.parse(native.settings()).glass !== 'auto') return;
  const t = []; let last = 0; moves = 0; timing = requestAnimationFrame(function f(now) {
    if (last) t.push(now - last); last = now; if (t.length < 45 && now - (t.start ??= now) < 4000) { timing = requestAnimationFrame(f); return; }
    timing = 0; if (document.hidden || moves < 8 || t.length < 20) return;
    if (t.filter((x) => x > 28).length > t.length / 3) strikes++; else strikes = Math.max(0, strikes - 1);
    if (strikes > 2) { strikes = 0; const next = Math.min(2, glassLevel(JSON.parse(native.settings())) + 1); try { localStorage.setItem('porda.lag', next); } catch {} dress(); say(next === 1 ? 'Blur glass from now on, so that this device stays quick' : 'Glass effect off from now on, so that this device stays quick'); }
  });
}, { passive: true });
/** Colours and avatar, as chosen in Settings. */
function dress() {
  if (!native) return; const v = JSON.parse(native.settings()), t = THEMES[v.theme] || THEMES.light, st = document.documentElement.style;
  ['--amber', '--ink', '--bg', '--up', '--up2', '--line'].forEach((k, i) => st.setProperty(k, t[i + 1])); st.setProperty('--glow', t[1] + '2e');
  const glass = glassLevel(v), weak = glass === 1 && v.glass === 'auto';
  document.body.classList.toggle('frost', glass === 1); document.body.classList.toggle('weak', weak); document.body.classList.toggle('lite', glass === 2); document.body.classList.toggle('old', !!v.old); dispatchEvent(new Event('glass')); $('meta[name=theme-color]').content = t[3];
  const m = $('#me'); if (m) { m.innerHTML = face(v); m.setAttribute('aria-label', (v.name ? v.name + ', ' : '') + 'settings'); }
}
/** A list to choose from, sliding up from the bottom. The Back button closes it. */
let shutSheet = null;
/** Slides away; it can no longer be touched while it does. */
function leave(d) { d.inert = true; d.classList.add('out'); setTimeout(() => d.remove(), 190); }
function sheet(title, options, now, done) {
  const d = document.createElement('div'), from = document.activeElement; d.className = 'sheet'; let chosen;
  d.innerHTML = `<div role="dialog" aria-modal="true" aria-label="${esc(title)}"><h2>${esc(title)}</h2>${options.map(([k, t, s]) => `<button data-v="${esc(k)}" class="${k === now ? 'on' : ''}"><span>${esc(t)}${s ? `<small>${esc(s)}</small>` : ''}</span></button>`).join('')}</div>`;
  history.pushState({ sheet: 1, d: deep() + 1 }, ''); document.body.append(d); (d.querySelector('.on') || d.querySelector('button')).focus();
  shutSheet = () => { shutSheet = null; leave(d); from?.focus?.(); if (chosen !== undefined) done(chosen); };
  d.onclick = (e) => { const b = e.target.closest('button'); if (b) chosen = b.dataset.v; if (b || e.target === d) history.back(); };
}
/** Something on top of the page that the Back button closes. */
function over(cls, html, from = document.activeElement) {
  const d = document.createElement('div'); d.className = cls; d.innerHTML = html; let then;
  history.pushState({ sheet: 1, d: deep() + 1 }, ''); document.body.append(d);
  shutSheet = () => { shutSheet = null; leave(d); if (then) then(); else from?.focus?.(); };
  return { d, close: (f) => { then = f; history.back(); } };
}
/** Asks for one line of text. */
function prompt1(title, { value = '', note = '', max = 24, pin = false, save = 'Save', extra = '' }, done) {
  const o = over('sheet', `<form role="dialog" aria-modal="true" aria-label="${esc(title)}"><h2>${esc(title)}</h2>${note ? `<p class="note">${note}</p>` : ''}<input ${pin ? 'type="password" inputmode="numeric" pattern="[0-9]*"' : ''} maxlength="${max}" autocomplete="off" aria-label="${esc(title)}" value="${esc(value)}"><div class="go">${extra}<button class="btn" type="button" data-no>Cancel</button><button class="btn save">${save}</button></div></form>`), i = $('input', o.d);
  i.focus(); i.select(); o.d.onclick = (e) => { if (e.target === o.d || e.target.closest('[data-no]')) o.close(); if (e.target.closest('[data-forgot]')) o.close(() => native.act('forgotpin')); };
  $('form', o.d).onsubmit = (e) => { e.preventDefault(); const n = i.value.trim(); o.close(() => done(n)); };
}
const rename = (now, done) => prompt1('Your name', { value: now }, done);
const FORGOT = WEB ? '' : '<button class="btn" type="button" data-forgot>Forgot</button>';
/** What Smart download does, told when it is switched on. */
function aboutSmart() {
  const o = over('sheet mid', `<div class="smart" role="dialog" aria-modal="true" aria-label="Smart download"><h2>Smart download is on</h2><ol><li>Download an episode of a series and watch it from Downloads or its page.</li><li>Within a minute the next episode starts to download, if you are on the network of the server.</li><li>When you watch that one, the one after it comes, and so on.</li></ol><p class="note">Only for series, and only for episodes you downloaded. It keeps to your other download settings.</p><div class="go"><button class="btn save">OK</button></div></div>`);
  $('.save', o.d).focus(); o.d.onclick = (e) => { if (e.target === o.d || e.target.closest('.save')) o.close(); };
}
function newPin(then) {
  const next = (old) => prompt1('New PIN', { pin: true, max: 4, note: '4 digits. It is asked when someone leaves a kids profile.' }, (a) => prompt1('Type it once more', { pin: true, max: 4 }, (b) => { const m = a !== b ? 'The two were not the same' : native.person('pin', old, a); say(m || 'PIN saved'); if (!m) then?.(); }));
  if (people().pin) prompt1('Current PIN', { pin: true, max: 8, save: 'Next', extra: FORGOT }, next); else next('');
}
function switchTo(id) { const go = (pin) => { const m = native.person('switch', id, pin); if (m) say(m); }; if (people().kids && people().pin) prompt1('PIN to leave the kids profile', { pin: true, max: 8, save: 'Open', extra: FORGOT }, go); else go(''); }
/** Choosing the part of a photo: drag to move, two fingers or the slider to zoom. The phone cuts it out of the full picture. */
function crop(stamp) {
  const o = over('crop', `<div role="dialog" aria-modal="true" aria-label="Your photo"><h2>Move and zoom</h2><div class="hole"><img alt="" draggable="false" src="${WEB ? native.picture() : '/pick?v=' + stamp}"></div><label>${pic(ICONS.zoom)}<input type="range" min="1" max="5" step="0.01" value="1" aria-label="Zoom"></label><div class="go"><button class="btn" data-c="no">Cancel</button><button class="btn save" data-c="yes" disabled>Use photo</button></div></div>`);
  const hole = $('.hole', o.d), img = $('img', o.d), bar = $('input', o.d), at = new Map(); let side = 1, base = 1, zoom = 1, x = 0, y = 0;   // x, y: the photo's corner inside the hole
  const put = () => { const w = img.naturalWidth * base * zoom, h = img.naturalHeight * base * zoom; x = Math.min(0, Math.max(side - w, x)); y = Math.min(0, Math.max(side - h, y)); img.style.width = w + 'px'; img.style.transform = `translate(${x}px,${y}px)`; bar.value = zoom; };
  const scale = (z, cx, cy) => { z = Math.max(1, Math.min(5, z)); x = cx - (cx - x) * z / zoom; y = cy - (cy - y) * z / zoom; zoom = z; put(); };
  const fit = () => { const mx = (side / 2 - x) / (base * zoom), my = (side / 2 - y) / (base * zoom), first = side === 1; side = hole.clientWidth; base = side / Math.min(img.naturalWidth, img.naturalHeight); x = side / 2 - (first ? img.naturalWidth / 2 : mx) * base * zoom; y = side / 2 - (first ? img.naturalHeight / 2 : my) * base * zoom; put(); };
  img.onload = () => { fit(); $('.save', o.d).disabled = false; }; img.onerror = () => o.close(() => say('This picture could not be opened'));
  new ResizeObserver(() => { if (img.naturalWidth && hole.clientWidth) fit(); }).observe(hole);
  bar.oninput = () => scale(+bar.value, side / 2, side / 2);
  hole.onpointerdown = (e) => { hole.setPointerCapture?.(e.pointerId); at.set(e.pointerId, [e.clientX, e.clientY]); };
  hole.onpointermove = (e) => {
    const was = at.get(e.pointerId); if (!was) return; const now = [e.clientX, e.clientY], box = hole.getBoundingClientRect();
    if (at.size === 1) { x += now[0] - was[0]; y += now[1] - was[1]; put(); }
    else { const [, other] = [...at].find(([k]) => k !== e.pointerId), d = (p) => Math.hypot(p[0] - other[0], p[1] - other[1]) || 1, mid = [(now[0] + other[0]) / 2, (now[1] + other[1]) / 2]; x += (now[0] - was[0]) / 2; y += (now[1] - was[1]) / 2; scale(zoom * d(now) / d(was), mid[0] - box.left, mid[1] - box.top); }
    at.set(e.pointerId, now);
  };
  hole.onpointerup = hole.onpointercancel = (e) => at.delete(e.pointerId);
  hole.onwheel = (e) => { e.preventDefault(); const b = hole.getBoundingClientRect(); scale(zoom * (e.deltaY < 0 ? 1.1 : 0.91), e.clientX - b.left, e.clientY - b.top); };
  o.d.onclick = (e) => { const c = e.target.closest('[data-c]')?.dataset.c; if (c === 'no') o.close(); if (c === 'yes') { const k = base * zoom; native.crop(-x / k / img.naturalWidth, -y / k / img.naturalHeight, side / k / Math.min(img.naturalWidth, img.naturalHeight)); o.close(); } };
}
if (native) addEventListener('photopicked', () => { if (!shutSheet) crop(Date.now()); });
const shelfTabs = (at) => `<nav class="tabs ${WEB ? 'two' : ''}" aria-label="Your films">${[...(SAVES ? [['/downloads', 'Downloads', TAB.Downloads]] : []), ['/history', 'History', TAB.clock], ...(native.shell ? [] : [['/mylist', 'Watchlist', TAB.heart]])].map(([u, t, i]) => `<a href="${u}" class="${u === at ? 'on' : ''}">${i}${t}</a>`).join('')}</nav>`;
const empty = (icon, title, text) => `<div class="empty"><i>${icon}</i><h2>${title}</h2><p>${text}</p></div>`;
const isSeen = (id) => store.read('watched', []).includes(id) || !!store.read('progress', {})[id]?.done;
/** Rating, story and cast; the page is complete without them. */
async function about(id) {
  const me = run; let a; try { a = await get('/api/about?id=' + id); } catch { return; }
  const box = $('#about'); if (me !== run || !box || !(a.story || a.rating || a.cast?.length)) return;
  const time = a.minutes ? `${a.minutes >= 60 ? Math.floor(a.minutes / 60) + ' h ' : ''}${a.minutes % 60 ? (a.minutes % 60) + ' min' : ''}` : '';
  box.innerHTML = `<div class="facts">${a.rating && a.votes > 4 ? `<b class="ring" style="--r:${a.rating * 10}%" aria-label="Rating ${a.rating.toFixed(1)} of 10"><span>${a.rating.toFixed(1)}</span></b>` : ''}${[time, ...(a.genres || [])].filter(Boolean).map((x) => { const g = native && GENRES.find((k) => k[1] === x); return g ? `<a href="/genre/${g[0]}">${esc(x)}</a>` : `<span>${esc(x)}</span>`; }).join('')}</div>${a.story ? `<p>${esc(a.story)}</p>` : ''}${a.by ? `<p class="by">Directed by <b>${esc(a.by)}</b></p>` : ''}${a.cast?.length ? `<ul>${a.cast.map((c) => `<li><b>${esc(c.name)}</b>${c.as ? `<span>${esc(c.as)}</span>` : ''}</li>`).join('')}</ul>` : ''}${a.from ? '' : `<small>Rating, story and cast: TMDB. This product uses the TMDB API but is not endorsed or certified by TMDB.</small>`}`;
  box.hidden = false; appear([box]);
}
const tools = (p, dice) => { const n = FILTER.filter((k) => p.get(k) && k !== 'k' && !(k === 'g' && location.pathname.startsWith('/genre/'))).length; return `<div class="quick"><button class="btn ${n ? 'ticked' : ''}" data-filter>${pic(ICONS.funnel)}Filter${n ? ` (${n})` : ''}</button>${dice ? `<button class="btn" data-lucky>${pic(ICONS.dice)}Surprise me</button>` : ''}</div>`; };
async function lucky(cat = '', p = new URLSearchParams()) { const l = Object.entries(store.read('progress', {})).sort((a, b) => b[1].at - a[1].at).slice(0, 30), like = WEB && l.length > 2 ? '&like=' + l[Math.floor(Math.random() * Math.random() * l.length)][0] + '&not=' + [...l.map((x) => x[0]), ...store.read('watched', [])].slice(0, 200).join() : ''; try { say('Looking for something'); const { id } = await get(`/api/random?cat=${cat}${chosen(p)}${like}`); if (id) { $('#toast').hidden = true; nav('/t/' + id); } else say('Nothing left to suggest here'); } catch { say('That did not work. Try again'); } }
function filterSheet(years, p) {
  const now = new Date().getFullYear(), y = years || Array.from({ length: now - 1979 }, (_, i) => now - i), tens = [...new Set(y.map((n) => Math.floor(n / 10) * 10))];
  const o = over('sheet', `<form role="dialog" aria-modal="true" aria-label="Filter"><h2>Filter</h2><label class="pickrow">Year<select name="y"><option value="">All years</option>${tens.map((n) => `<option value="${n}s">${n}s</option>`).join('')}${y.map((n) => `<option>${n}</option>`).join('')}</select></label>
    ${native && !location.pathname.startsWith('/genre/') ? `<label class="pickrow">Genre<select name="g"><option value="">All genres</option>${[...GENRES].sort((a, b) => (a[1] < b[1] ? -1 : 1)).map(([k, t]) => `<option value="${k}">${t}</option>`).join('')}</select></label>` : ''}<label class="pickrow">Quality<select name="r"><option value="">Any</option><option value="720">720p or better</option><option value="1080">1080p or better</option></select></label>${[['d', 'Dual or multi audio only'], ['nc', 'No cinema recordings (CAM)'], ['h', 'Hide what I watched']].map(([k, t]) => `<label class="switch"><span>${t}</span><input type="checkbox" name="${k}" ${p.get(k) ? 'checked' : ''}></label>`).join('')}
    <div class="go"><button class="btn" type="button" data-reset>Reset</button><button class="btn save">Show</button></div></form>`), f = $('form', o.d);
  f.y.value = p.get('y') || ''; f.r.value = p.get('r') || ''; if (f.g) f.g.value = p.get('g') || '';
  const go = (clear) => { const n = new URLSearchParams(location.search); FILTER.forEach((k) => k !== 'k' && n.delete(k)); if (!clear) { if (f.y.value) n.set('y', f.y.value); if (f.r.value) n.set('r', f.r.value); if (f.g?.value) n.set('g', f.g.value); ['d', 'nc', 'h'].forEach((k) => f[k].checked && n.set(k, '1')); } o.close(() => nav(location.pathname + (String(n) ? '?' + n : ''), true)); };
  f.onsubmit = (e) => { e.preventDefault(); go(); }; o.d.onclick = (e) => { if (e.target.closest('[data-reset]')) go(true); else if (e.target === o.d) o.close(); };
}
const short = (f) => (f.ep != null ? 'episode ' + f.ep : '');
let after = null;
/** Cards in blocks of twelve, which fills whole lines with 2, 3, 4, 6 or 12 beside each other. The browser leaves blocks far from the screen alone. */
const blocks = (l, one) => { let h = ''; for (let n = 0; n < l.length; n += 12) h += `<div class="grid block">${l.slice(n, n + 12).map(one).join('')}</div>`; return h; };
/** How tall a block is on this screen, so that the ones not drawn yet take the right room. */
const measure = () => { const b = main.querySelectorAll('.block'); if (b.length > 1) main.style.setProperty('--block', b[0].offsetHeight + 'px'); };
const facts = (i) => [years(i), i.seasons > 1 ? `${i.seasons} seasons` : '', i.show ? `${i.n} episodes` : '', resName(i.res), i.audio].filter(Boolean).map((x) => `<span>${esc(x)}</span>`).join('') + (i.cam ? '<span class="cam">Cinema recording</span>' : '') + (i.catLabel && !i.groups ? `<span>${esc(i.catLabel)}</span>` : '');

async function listing(title, cat, p) {
  const sub = p.get('in') || '', sort = p.get('sort') || (cat === 'imdb' ? 'rank' : 'recent'), url = (n) => `/api/list?cat=${cat}&sort=${sort}&sub=${encodeURIComponent(sub)}&page=${n}${chosen(p)}`;
  const d = await get(url(0)); let page = 0, busy = false, full = d.items.length === 60;
  // Back from a film: as many pages as there were, so that the place is still there.
  for (const m of await Promise.all(Array.from({ length: full ? Math.min(15, history.state?.n || 0) : 0 }, (_, i) => get(url(i + 1)).catch(() => null)))) { if (!m) break; d.items.push(...m.items); page++; full = m.items.length === 60; }
  const cards = (l) => blocks(l, (i) => card(i, { cat: !cat }));
  after = () => {
    const go = (k, v) => { const n = new URLSearchParams(location.search); v ? n.set(k, v) : n.delete(k); nav(location.pathname + (String(n) ? '?' + n : ''), true); };
    main.onclick = (e) => { const b = e.target.closest('[data-in]'); if (b) go('in', b.dataset.in); const kd = e.target.closest('[data-kindof]'); if (kd) go('k', kd.dataset.kindof); if (e.target.closest('[data-filter]')) filterSheet(d.years || [], p); if (e.target.closest('[data-lucky]')) lucky(cat, p); };
    if ($('select', main)) $('select', main).onchange = (e) => go('sort', e.target.value);
    watcher = new IntersectionObserver(async (e) => { if (!e[0].isIntersecting || busy) return; busy = true; const me = run; let m; try { m = await get(url(page + 1)); } catch { setTimeout(() => { busy = false; if (me === run) { watcher.unobserve($('.more')); watcher.observe($('.more')); } }, 3000); return; } if (me !== run) return; page++; busy = false;
      $('.more').insertAdjacentHTML('beforebegin', cards(m.items)); history.replaceState({ ...history.state, n: page }, ''); if (m.items.length < 60) watcher.disconnect(); else { watcher.unobserve($('.more')); watcher.observe($('.more')); } }, { rootMargin: '2000px' });
    if (full) watcher.observe($('.more'));
  };
  const sorts = { recent: 'Newest upload', year: 'Newest release', title: 'A to Z', ...(cat === 'imdb' ? { rank: 'IMDb rank' } : {}) };
  return `<div class="page"><header><h1>${esc(title)}</h1><span class="count">${cat || p.get('g') ? d.total.toLocaleString('en') + ' titles' : ''}</span>${cat || p.get('g') ? `<select aria-label="Sort by">${Object.entries(sorts).map(([k, v]) => `<option value="${k}" ${k === sort ? 'selected' : ''}>${v}</option>`).join('')}</select>` : ''}</header>
    ${native ? tools(p, true) : ''}${native && !cat && p.get('g') ? `<div class="chips">${[['', 'All'], ['movie', 'Movies'], ['show', 'Series']].map(([k, t]) => `<button data-kindof="${k}" class="${(p.get('k') || '') === k ? 'on' : ''}">${t}</button>`).join('')}</div>` : ''}${d.subs.length > 1 ? `<div class="chips"><button data-in="" class="${sub ? '' : 'on'}">All</button>${d.subs.map((s) => `<button data-in="${esc(s)}" class="${s === sub ? 'on' : ''}">${esc(s)}</button>`).join('')}</div>` : ''}${d.items.length ? '' : '<p class="note">Nothing fits. Change the filter or the section.</p>'}${cards(d.items)}<div class="more"></div></div>`;
}

// ---- moving around
let dock = null;
if (!native.tv() && (!WIDE || native.shell)) {   // phones and the Windows app: the sections sit in a bar at the bottom, under the thumb
  dock = document.createElement('nav'); dock.id = 'dock'; dock.setAttribute('aria-label', 'Sections'); document.body.classList.add('docked');
  dock.innerHTML = [['Home', '/'], ['Movies', '/g/Movies'], ['Series', '/g/Series'], ['Animation', '/g/Animation'], ['Genre', '/g/Genre'], ...(SAVES ? [['Downloads', '/downloads']] : []), ...(WEB ? [['Watchlist', '/mylist']] : [])].map(([t, u]) => `<a href="${u}" data-tab="${t}">${TAB[t]}<span>${t}</span></a>`).join('');
  document.body.append(dock);
  // Out of the way only while the keyboard is really open. The Back key closes it without the search box losing its focus, so focus says nothing.
  let tall = innerHeight, wide = innerWidth;
  const keyboard = (is) => { const was = document.body.classList.contains('typing'); document.body.classList.toggle('typing', is); if (was && !is) document.activeElement?.blur?.(); };
  addEventListener('keyboard', (e) => keyboard(e.detail));   // said by Android itself
  addEventListener('resize', () => { if (innerWidth !== wide) { wide = innerWidth; tall = innerHeight; } tall = Math.max(tall, innerHeight); keyboard(innerHeight < tall - 140); });
}
const catNow = () => { const s = location.pathname.split('/'); return s[1] === 'c' ? s[2] : s[1] === 'search' ? new URLSearchParams(location.search).get('c') || '' : ''; };
/** Which block of a long list is on the screen, and where: heights further up are only guessed, so pixels alone would miss the place. */
const place = () => { const b = [...main.querySelectorAll('.block')], i = b.findIndex((x) => x.getBoundingClientRect().bottom > 120); return i < 0 ? null : [i, b[i].getBoundingClientRect().top]; };
function settle([i, top], me, left = 24) { const b = main.querySelectorAll('.block')[i]; if (!b || me !== run || pressed) return; const off = b.getBoundingClientRect().top - top; if (Math.abs(off) > 1) scrollBy(0, off); if (left) requestAnimationFrame(() => settle([i, top], me, left - 1)); }
/** How many steps this page is away from the start. */
const deep = () => history.state?.d || 0;
function nav(url, replace) { if (!replace) history.replaceState({ ...history.state, y: scrollY, b: place() }, ''); history[replace ? 'replaceState' : 'pushState']({ d: deep() + (replace ? 0 : 1) }, '', url); render(); }
/** A section of the bar always lies right above Home: going from one to the next leaves no trail, and Back from any of them is Home. */
let bound = null;
function section(url) {
  const n = deep(); if (n === 1 && url === location.pathname + location.search) return render(); if (bound !== null) { bound = url; return; }
  if (!n) { history.replaceState({ ...history.state, y: scrollY, b: place() }, ''); bound = url; return land(); }
  bound = url; history.go(-n); setTimeout(() => { if (bound !== null) land(); }, 600);
}
function land() { const url = bound; bound = null; history.replaceState(location.pathname === '/' ? { ...history.state, d: 0 } : { d: 0 }, '', '/'); if (url !== '/') history.pushState({ d: 1 }, '', url); render(); }
/** One step back. False when there is none: then the phone leaves the app. */
function back() { if (deep()) { history.back(); return true; } if (location.pathname === '/') return false; history.replaceState({ d: 0 }, '', '/'); render(); return true; }
window.zback = back;
/** Something new comes in softly. Without moving parts on phones where animations are switched off. */
const calm = matchMedia('(prefers-reduced-motion:reduce)');
function appear(l, up = 0, ms = 200) { if (calm.matches || document.hidden) return; for (const x of l) x?.animate?.([{ opacity: 0, transform: up ? `translateY(${up}px)` : 'none' }, { opacity: 1, transform: 'none' }], { duration: ms, easing: 'cubic-bezier(.2,.7,.3,1)' }); }
/** The colours of the film on the screen, far behind everything. The picture is blurred already, so this costs nothing while scrolling. */
let lit = '';
function ambient(id) {
  if (!native || lit === id) return; lit = id; let box = $('#ambient'); if (!box) { box = document.createElement('div'); box.id = 'ambient'; if (WEB) box.className = 'webart'; document.body.prepend(box); }
  const old = [...box.children]; if (!id) { old.forEach((x) => x.classList.remove('on')); setTimeout(() => old.forEach((x) => x.remove()), 700); return; }
  const i = new Image(); i.alt = ''; i.onload = () => { if (lit !== id) return i.remove(); i.classList.add('on'); setTimeout(() => old.forEach((x) => x.remove()), 700); }; i.onerror = () => i.remove(); i.src = WEB ? `/img/${id}?w=320` : `/frame/${id}?w=1600&soft=1`; box.append(i);
}
let unlively = null;
/** Lists of films take the colours of what is on the screen, like Home does: of the film in the middle while scrolling, and of the next one now and then. */
let tintWait = 0, tinted = null;
const listed = () => /^\/(g|c|genre|search|recent|mylist|history|downloads)(\/|$)/.test(location.pathname);
function tint(step) {
  if (!native || !listed() || document.hidden || closePlayer) return;
  const l = [...main.querySelectorAll('.card .pic img,.gtile img,.dl .pic img')].filter((x) => { const r = x.getBoundingClientRect(); return r.width && r.bottom > 120 && r.top < innerHeight - 60 && r.right > 0 && r.left < innerWidth; });
  if (!l.length) return; const now = l.indexOf(tinted), off = (x) => { const r = x.getBoundingClientRect(); return Math.abs(r.top + r.height / 2 - innerHeight / 2) + Math.abs(r.left + r.width / 2 - innerWidth / 2) / 3; };
  if (now >= 0 && !step) return; tinted = now >= 0 ? l[(now + 1) % l.length] : l.reduce((a, x) => (off(x) < off(a) ? x : a));
  const id = /\/img\/([^?]+)/.exec(tinted.getAttribute('src') || '')?.[1]; if (id) ambient(id);
}
addEventListener('scroll', () => { clearTimeout(tintWait); tintWait = setTimeout(tint, 220); }, { passive: true });
setInterval(() => { if (!calm.matches && !shutSheet && !pressed) tint(true); }, 7000);
/** The row of big posters at the top of the home page: the one in the middle colours the page. */
function startFlow() {
  const f = $('.flow', main), l = [...f.children]; let t = 0; const at = () => { const m = f.scrollLeft + f.clientWidth / 2; return l.reduce((a, x, i) => (Math.abs(x.offsetLeft + x.offsetWidth / 2 - m) < Math.abs(l[a].offsetLeft + l[a].offsetWidth / 2 - m) ? i : a), 0); };
  const go = (i, smooth) => f.scrollTo({ left: l[i].offsetLeft + l[i].offsetWidth / 2 - f.clientWidth / 2, behavior: smooth ? 'smooth' : 'instant' });
  const first = l.length > 2 ? 1 : 0; go(first); ambient(l[first].dataset.id); let touched = 0; unlively?.(); unlively = lively(f, go, at); const nudge = (d) => { touched = Date.now(); go((at() + d + l.length) % l.length, true); };
  if ($('.fnav.l', main)) { $('.fnav.l', main).onclick = () => nudge(-1); $('.fnav.r', main).onclick = () => nudge(1); }
  f.addEventListener('scroll', () => { clearTimeout(t); t = setTimeout(() => f.isConnected && ambient(l[at()].dataset.id), 160); }, { passive: true }); f.addEventListener('pointerdown', () => { touched = Date.now(); }, { passive: true });
  if (!calm.matches) heroTimer = setInterval(() => { if (!document.hidden && !pressed && !shutSheet && scrollY < 300 && Date.now() - touched > 12000 && !$('.flow:hover', main)) go((at() + 1) % l.length, true); }, 7000);
}
let pressed = false, shownAt = '';
addEventListener('pointerdown', () => { pressed = true; }, { capture: true, passive: true });
for (const k of ['pointerup', 'pointercancel']) addEventListener(k, () => { setTimeout(() => { pressed = false; }, 60); }, { capture: true, passive: true });
async function render(y = 0) {
  const [, page = '', ...rest] = location.pathname.split('/'), p = new URLSearchParams(location.search);
  if (page === 'watch') return watch(rest);
  closePlayer?.(); closePlayer = null; leaveRoom(); document.body.classList.toggle('insettings', !!native && page === 'settings'); if (page !== 'settings') setWords = '';
  if (behind === location.href && main.innerHTML && page !== 't' && page !== '') { behind = null; return; }
  behind = null; const me = ++run, c = catNow();
  if (native && page !== 'search' && document.activeElement === q) q.blur();
  scope.hidden = !c; scope.textContent = c ? label(c) : ''; scope.setAttribute('aria-label', `Searching in ${label(c)} only. Click to search everything.`);
  q.placeholder = !native.tv() && !WIDE ? 'Search' : c ? `Search in ${label(c)}` : 'Search all movies, series and shows';
  if (page !== 'search') q.value = ''; else if (document.activeElement !== q) q.value = p.get('q') || '';
  drawNav();
  let html, then; try { after = null; html = await (pages[page || 'home'] || pages.home)(rest, p); then = after; } catch (e) { html = `<div class="page"><header><h1>Could not open this page</h1></header><p class="note">${esc(e.message === 'Failed to fetch' ? !WEB || native.shell ? 'The media server did not answer. Are you on your home network?' : 'The Zinema server is not running. Start it with start.bat, then reload.' : e.message)} <a href="/">Go to the home page</a></p></div>`; }
  if (me !== run) return;
  watcher?.disconnect(); clearInterval(heroTimer); main.onclick = null; if (page !== 't' && page && !listed()) ambient(''); const tabbed = !!$('.tabs', main); main.innerHTML = html; then?.(); measure(); tinted = null; clearTimeout(tintWait); tintWait = setTimeout(tint, 60);
  const on = $('.chips .on', main); if (on && page !== 't') on.parentElement.scrollLeft = on.offsetLeft - 24;
  scrollTo(0, y); if (y && history.state?.b) settle(history.state.b, me); native?.ready?.();
  // A new page fades in, a new choice on the same page only changes its list; drawing the same page again moves nothing.
  const was = shownAt, now = location.pathname, full = now + location.search; shownAt = full;
  if (was && was !== full && !(page === 'search' && was.startsWith('/search'))) appear(tabbed && $('.tabs', main) ? [...$('.tabs', main).parentElement.children].filter((x) => !x.matches('.tabs,.sethead,.setfind')) : was.split('?')[0] === now ? [$('.grid', main)] : [main], y || tabbed ? 0 : 10);
  if ($('.slide', main) && !calm.matches) heroTimer = setInterval(() => { if (!document.hidden && !closePlayer && !pressed && scrollY < 300 && !$('.hero:hover')) slide(); }, 8000);
  document.title = page === 't' || page === 'c' ? `${$('h1', main)?.textContent} – ${status.name}` : status.name || 'Zinema';
}
function slide(n) { const s = [...main.querySelectorAll('.slide')], d = [...main.querySelectorAll('.dots button')]; if (!s.length) return; const c = s.findIndex((x) => x.classList.contains('on')); n ??= (c + 1) % s.length; s.forEach((x, i) => x.classList.toggle('on', i === n)); d.forEach((x, i) => x.classList.toggle('on', i === n)); }

async function watch([id, fid]) {
  const me = ++run; closePlayer?.(); closePlayer = null;
  let d; try { d = await get('/api/item?id=' + id); } catch { return nav('/', true); }
  if (me !== run) return;
  if (!main.innerHTML) drawNav();
  const all = d.groups.flatMap((g) => g.files.map((f) => ({ ...f, group: g.name }))), pr = store.read('progress', {})[id];
  const file = all.find((f) => f.id === (fid || (!pr?.done && pr?.f) || d.best)) || all.find((f) => f.id === d.best) || all[0], next = d.show ? all[all.indexOf(file) + 1] : null, prev = d.show ? all[all.indexOf(file) - 1] : null;
  document.title = `${d.title} – ${status.name}`;
  fetch('/api/played?id=' + id, { method: 'POST' }).catch(() => {});
  const back = () => { if (history.state?.in) history.back(); else nav('/t/' + id, true); };
  closePlayer = openPlayer($('#player'), {
    item: d, file, next, prev, start: pr?.f === file.id && !pr.done ? pr.t : store.read('at', {})[file.id] || 0,
    onClose: back, files: all, onOpen: (f) => { history.replaceState(history.state, '', `/watch/${id}/${f}`); render(); }, native: WEB ? native : null, onNext: () => { if (next) { history.replaceState(history.state, '', `/watch/${id}/${next.id}`); render(); } },
    onProgress(t, dur) {
      if (!dur) return; const end = t > dur * 0.95, all = store.read('progress', {}), eps = store.read('eps', {}), at = store.read('at', {});
      all[id] = end && next ? { f: next.id, t: 0, d: dur, at: Date.now() } : { f: file.id, t, d: dur, at: Date.now(), done: end || undefined };
      eps[file.id] = Math.min(100, Math.round((t / dur) * 100)); if (end) delete at[file.id]; else at[file.id] = Math.round(t);
      store.write('progress', all); store.write('eps', eps); store.write('at', at);
    },
  });
}

const own = { Animation: ['anime', 'animation-1080p', 'animation'], Others: ['documentary', 'wrestling', 'tutorial'] };
const by = (g) => (own[g] ? own[g].map((k) => status.cats.find((x) => x.key === k)).filter(Boolean) : status.cats.filter((x) => x.group === g && !Object.values(own).flat().includes(x.key)));
const group = (g) => (g === 'Others' || g === 'Genre' ? [...by('More'), ...by('Others')] : by(g));   // the bottom bar has no place of its own for the TV shows
function drawNav() {
  const c = catNow(), at = location.pathname;
  const link = (x, n) => `<a href="/c/${x.key}" class="${x.key === c ? 'on' : ''}">${esc(x.label)}${n ? `<span>${x.count.toLocaleString('en')}</span>` : ''}</a>`;
  const menu = (g) => (by(g).length ? `<div><button aria-expanded="false" class="${by(g).some((x) => x.key === c) ? 'on' : ''}">${g}</button><div class="drop ${by(g).length > 5 ? 'two' : ''}">${by(g).map((x) => link(x, 1)).join('')}</div></div>` : '');
  $('#nav').innerHTML = `<a href="/" class="${at === '/' ? 'on' : ''}">Home</a>${menu('Movies')}${menu('Series')}${menu('Animation')}<a href="/g/Genre" class="${at === '/g/Genre' || at.startsWith('/genre/') || ['documentary', 'shows', 'wrestling', 'tutorial'].includes(c) ? 'on' : ''}">Genre</a>`;
  if (dock) {
    let n = 0; dock.querySelectorAll('a').forEach((x) => { const t = x.dataset.tab, show = ['Home', 'Genre', 'Downloads', 'Watchlist'].includes(t) || !status.cats.length || group(t).length > 0; x.hidden = !show; n += show; }); dock.style.gridTemplateColumns = `repeat(${n},1fr)`;
    const tab = at === '/' ? 'Home' : at === '/mylist' && WEB ? 'Watchlist' : ['/downloads', '/history', '/mylist'].includes(at) ? (SAVES ? 'Downloads' : 'Watchlist') : at === '/g/Others' || at.startsWith('/genre/') ? 'Genre' : at.startsWith('/g/') ? decodeURIComponent(at.slice(3)) : c ? ['Movies', 'Series', 'Animation', 'Genre'].find((g) => group(g).some((x) => x.key === c)) : '';
    if (tab) { dock.style.setProperty('--n', n); dock.style.setProperty('--i', [...dock.querySelectorAll('a:not([hidden])')].findIndex((x) => x.dataset.tab === tab)); }
    if (tab) dock.querySelectorAll('a').forEach((x) => { const on = x.dataset.tab === tab; x.classList.toggle('on', on); on ? x.setAttribute('aria-current', 'page') : x.removeAttribute('aria-current'); });
  }
  $('#back')?.classList.toggle('gone', at === '/' && !deep());
  document.querySelectorAll('.mine').forEach((m) => m.classList.toggle('on', at === m.getAttribute('href')));
}
if (native.shell) {   // in full screen the buttons of the window come down when the mouse touches the upper edge on their side, the right half
  const r = document.createElement('div'), cross = '<path d="M6 6l12 12M18 6 6 18"/>'; r.id = 'ribbon'; r.inert = true; r.innerHTML = `<span>Zinema</span><button data-w="min" aria-label="Minimize">${pic('<path d="M6 12h12"/>')}</button><button data-w="unfull" aria-label="Leave full screen">${pic('<rect x="5" y="9" width="10" height="10" rx="1.5"/><path d="M9 9V5h10v10h-4"/>')}</button><button data-w="close" aria-label="Close">${pic(cross)}</button>`;
  document.body.append(r); let full = !!window.Shell.info().full; const show = (is) => { r.classList.toggle('show', is); r.inert = !is; if (is) $('span', r).textContent = document.title; };
  r.onclick = (e) => { const w = e.target.closest('button')?.dataset.w; if (w) { show(false); native.act(w); } }; addEventListener('fullchange', (e) => { full = e.detail; show(false); });
  addEventListener('mousemove', (e) => { if (full && e.clientY <= 1 && e.clientX >= innerWidth / 2) show(true); else if (e.clientY > 56 || e.clientX < innerWidth / 2) show(false); }, { capture: true, passive: true }); document.documentElement.addEventListener('mouseleave', (e) => { if (e.clientY > 2) show(false); });
}
if (native.shell) {   // a browser and a phone have a Back button of their own, a window has not
  const b = document.createElement('button'); b.id = 'back'; b.type = 'button'; b.setAttribute('aria-label', 'Back'); b.title = 'Back'; b.innerHTML = pic('<path d="m14.5 6-6 6 6 6"/>'); b.onclick = back; $('.bar').prepend(b);
  addEventListener('keydown', (e) => { if (e.altKey && e.key === 'ArrowLeft') { e.preventDefault(); back(); } }); addEventListener('mouseup', (e) => { if (e.button === 3) { e.preventDefault(); back(); } });
}
const navEl = $('#nav'), shut = () => navEl.querySelectorAll('.open').forEach((d) => { d.classList.remove('open'); d.firstChild.setAttribute('aria-expanded', 'false'); });
const open = (d) => { shut(); d.classList.add('open'); d.firstChild.setAttribute('aria-expanded', 'true'); };
// The mouse may leave the list for a moment, on its way over the gap below the button or across the next one.
let menuAt = 0; const soon = (f, ms) => { clearTimeout(menuAt); menuAt = setTimeout(f, ms); };
navEl.addEventListener('pointerover', (e) => { if (e.pointerType !== 'mouse') return; const d = e.target.closest('#nav>div'); if (d?.classList.contains('open')) return clearTimeout(menuAt); if (d) soon(() => open(d), $('.open', navEl) ? 180 : 0); else soon(shut, 300); });
navEl.addEventListener('pointerleave', (e) => { if (e.pointerType === 'mouse') soon(shut, 400); });
navEl.addEventListener('click', (e) => { const b = e.target.closest('#nav>div>button'); if (b) { const o = b.parentNode.classList.contains('open'); if (e.pointerType === 'mouse') return open(b.parentNode); o ? shut() : open(b.parentNode); } });

document.addEventListener('click', (e) => {
  const pl = e.target.closest('[data-play]'); if (pl) { e.preventDefault(); native.play(pl.dataset.play, ''); return; }
  const g = e.target.closest('[data-get]'); if (g) { e.preventDefault(); return fetchFile(g.dataset.of, g.dataset.get); }
  if (e.target.closest('.quick [data-lucky]') && location.pathname === '/') return lucky();
  const x = e.target.closest('[data-remove]'); if (x) { e.preventDefault(); if (native) { native.forget(x.dataset.remove); x.closest('.card').remove(); return; } const p = store.read('progress', {}); delete p[x.dataset.remove]; store.write('progress', p); x.closest('.card').remove(); return; }
  const m = e.target.closest('[data-mine]'); if (m) { const id = m.dataset.mine, l = store.read('list', []), on = l.includes(id); store.write('list', on ? l.filter((i) => i !== id) : [id, ...l]); if (m.matches('.act')) { m.classList.toggle('ticked', !on); m.setAttribute('aria-pressed', !on); } else m.textContent = on ? `Add to ${MINE}` : `Remove from ${MINE}`; return; }
  const s = e.target.closest('[data-slide]'); if (s) return slide(+s.dataset.slide);
  const w = e.target.closest('.arrow'); if (w) { const t = $('.strip', w.parentNode); return t.scrollBy({ left: (w.classList.contains('r') ? 1 : -1) * t.clientWidth * 0.85, behavior: 'smooth' }); }
  if (e.target.closest('[data-everywhere]')) return everywhere();
  if (!e.target.closest('#nav>div')) shut();
  const a = e.target.closest('a[href^="/"]'); if (!a || a.hasAttribute('download') || e.ctrlKey || e.metaKey || e.shiftKey || e.button) return;
  e.preventDefault(); shut(); const u = a.getAttribute('href'); if (u.startsWith('/t/')) keepSearch();
  if (a.matches('.round[aria-label=Back]') && deep()) return void back();
  if (a.closest('#dock,#nav,.mine,.logo')) { q.blur(); return section(u); }
  if ('swap' in a.dataset) return nav(u, true);
  if (!WEB && u.startsWith('/watch/')) { const [, , id, fid = ''] = u.split('/'); native.play(id, fid); return; }
  if (u.startsWith('/watch/')) openFilm(u); else { q.blur(); nav(u); }
});
function openFilm(u) { if (WEB) touchStart(); behind = location.href; history.replaceState({ ...history.state, y: scrollY, b: place() }, ''); history.pushState({ in: 1, d: deep() + 1 }, '', u); render(); }
addEventListener('openfilm', (e) => openFilm(e.detail));
// The browser saves the file itself; the app puts it in its own Downloads page.
function fetchFile(title, file) {
  const m = native.download('add', file, title); say(m || (SAVES ? 'Added to Downloads' : 'Download started'), SAVES ? 'Open' : '', () => nav('/downloads'));
}
// Deleting waits a few seconds for Undo; leaving the app or deleting something else makes it final at once.
const binned = new Map(); let binTimer = 0, redraw = null;
function empties() { clearTimeout(binTimer); for (const id of binned.keys()) native.download('delete', id); binned.clear(); }
function bin(ids) {
  if (!ids.length) return; empties();
  const l = JSON.parse(native.downloads()); let bytes = 0;
  for (const id of ids) { const d = l.find((x) => x.id === id); if (!d) continue; const on = d.state === 'running' || d.state === 'queued'; if (on) native.download('pause', id); bytes += d.got; binned.set(id, on); }
  binTimer = setTimeout(empties, 6000);
  say(`${ids.length === 1 ? 'Deleted' : ids.length + ' deleted'}, ${size(bytes)} freed`, 'Undo', () => { clearTimeout(binTimer); for (const [id, on] of binned) if (on) native.download('resume', id); binned.clear(); redraw?.(); }, 5800);
}
if (native) document.addEventListener('visibilitychange', () => { if (document.hidden && binned.size) { empties(); $('#toast').hidden = true; } });
let quiet = 0;
function say(text, button, then, ms) { const t = $('#toast'); t.textContent = text; if (button) { const b = document.createElement('button'); b.textContent = button; b.onclick = () => { t.hidden = true; then(); }; t.append(b); } t.hidden = false; clearTimeout(quiet); t.classList.remove('out'); quiet = setTimeout(() => { t.classList.add('out'); quiet = setTimeout(() => { t.hidden = true; t.classList.remove('out'); }, 170); }, ms || (button ? 9000 : 3500)); }
if (native) { document.body.classList.add('app'); $('.bar').insertAdjacentHTML('beforeend', '<a id="me" class="face" href="/settings/profile"></a>'); dress(); $('.mine').textContent = 'Watchlist'; $('.mine').insertAdjacentHTML('beforebegin', `${SAVES ? '<a class="mine dlink" href="/downloads">Downloads</a>' : ''}${WEB ? '<a class="mine dlink" href="/history">History</a>' : ''}`); if (WIDE) document.body.classList.add('wide'); if (WEB) document.body.classList.add('web'); if (WEB && !native.shell) document.body.classList.add('plain'); addEventListener('pordaback', () => { if (/^\/($|t\/|history)/.test(location.pathname)) render(scrollY); }); }
addEventListener('popstate', (e) => { if (bound !== null) { shutSheet?.(); return land(); } if (shutSheet) return shutSheet(); render(e.state?.y || 0); });
/** A newer version: a message in the middle of the screen. The cross puts this version away for good, Back only for now. */
let offered = '';
function offer() {
  const u = JSON.parse(native.update()); if (!u.ask || offered === u.name || people().kids) return;
  if (closePlayer || shutSheet) return void setTimeout(offer, 5000);   // not over a film or another question
  offered = u.name;
  const o = over('sheet mid', `<div role="dialog" aria-modal="true" aria-label="New version"><button class="cross" aria-label="Close">${pic('<path d="M6 6l12 12M18 6 6 18"/>')}</button><h2>Zinema version ${esc(u.name)}</h2><p></p><i class="meter"><i></i></i><button class="btn save"></button></div>`), b = $('.save', o.d);
  const draw = () => { if (!o.d.isConnected || o.d.inert) return clearInterval(t); const n = JSON.parse(native.update()), on = n.state === 'loading' || n.state === 'checking';
    $('p', o.d).textContent = { available: `A new version is ready${n.size ? ', ' + gb(n.size) : ''}.`, loading: `Downloading, ${n.progress}%`, ready: 'Downloaded. Android asks before it installs.', failed: n.error }[n.state] || '';
    $('.meter', o.d).style.visibility = on ? '' : 'hidden'; $('.meter i', o.d).style.width = n.progress + '%'; b.disabled = on; b.textContent = { ready: 'Install', failed: 'Try again' }[n.state] || 'Update'; };
  const t = setInterval(draw, 500); draw(); b.focus();
  b.onclick = () => { native.act('update'); draw(); }; $('.cross', o.d).onclick = () => { native.act('skipupdate'); o.close(); };
}
if (native) { addEventListener('updateready', offer); setTimeout(offer, 2500); }
if (native) addEventListener('settingschange', () => { dress(); if (location.pathname.startsWith('/settings') && !shutSheet) render(scrollY); });
history.scrollRestoration = 'manual';

// ---- search: every key press searches, inside the open section when there is one
let typing = 0;
const live0 = () => location.pathname === '/search';
function find(c = catNow()) {
  const t = q.value, u = t.trim() || c ? (t.trim() ? `/search?q=${encodeURIComponent(t.trim())}${c ? '&c=' + c : ''}${live0() ? chosen(new URLSearchParams(location.search)) : ''}` : `/c/${c}`) : '/', live = location.pathname === '/search';
  if (u === location.pathname + location.search) return; nav(u, live);
}
q.addEventListener('input', () => { clearTimeout(typing); typing = setTimeout(find, 90); });
$('#search').addEventListener('submit', (e) => { e.preventDefault(); clearTimeout(typing); find(); keepSearch(); q.blur(); });
// Earlier searches, under the box while it is empty; and speaking instead of typing.
if (native) {
  if (!WEB || native.voice) $('#search').insertAdjacentHTML('beforeend', `<button type="button" id="mic" aria-label="Search by voice">${pic(ICONS.mic)}</button>`); if ($('#mic')) $('#mic').onclick = () => native.act('voice');
  const box = document.createElement('div'); box.id = 'recent'; box.hidden = true; $('#top').append(box);
  const draw = () => { const l = store.read('searches', []); box.hidden = !(document.activeElement === q && !q.value.trim() && l.length); if (!box.hidden) box.innerHTML = l.map((t) => `<button type="button">${pic(ICONS.clock)}<span>${esc(t)}</span></button>`).join('') + '<button type="button" class="wipe">Clear searches</button>'; };
  q.addEventListener('focus', draw); q.addEventListener('input', draw); q.addEventListener('blur', () => setTimeout(draw, 150));
  box.onpointerdown = (e) => e.preventDefault();
  box.onclick = (e) => { const b = e.target.closest('button'); if (!b) return; if (b.className === 'wipe') { store.write('searches', []); return draw(); } q.value = b.textContent; box.hidden = true; find(); q.blur(); };
  addEventListener('voice', (e) => { q.value = e.detail; find(); keepSearch(); });
}
function keepSearch() { if (!native || !live0()) return; const t = (new URLSearchParams(location.search).get('q') || '').trim(); if (t.length < 2) return; store.write('searches', [t, ...store.read('searches', []).filter((x) => x.toLowerCase() !== t.toLowerCase())].slice(0, 12)); }
function everywhere() { if (q.value.trim()) find(''); else nav('/'); q.focus(); }
scope.onclick = everywhere;
addEventListener('keydown', (e) => { if (e.key === '/' && !closePlayer && !/INPUT|SELECT/.test(document.activeElement.tagName)) { e.preventDefault(); q.focus(); q.select(); } if (e.key === 'Escape') { shut(); if (document.activeElement === q) q.blur(); } });

// ---- TV remote: the arrows go to the nearest thing in that direction
if (native?.tv()) {
  document.body.classList.add('tv');
  addEventListener('keydown', (e) => {
    const d = { ArrowLeft: [-1, 0], ArrowRight: [1, 0], ArrowUp: [0, -1], ArrowDown: [0, 1] }[e.key], from = document.activeElement;
    if (!d || (from === q && d[0] && q.value) || (from?.tagName === 'SELECT' && d[1])) return;
    const all = [...document.querySelectorAll('a[href],button,input,select')].filter((x) => x.tabIndex >= 0 && !x.disabled && x.offsetParent !== null && !x.closest('.slide:not(.on),.out'));
    const a = from && from !== document.body ? from.getBoundingClientRect() : { left: 0, right: 0, top: 0, bottom: 0, width: 0, height: 0 };
    let best = null, low = Infinity;
    for (const x of all) {
      if (x === from || (from !== document.body && from?.contains(x))) continue;
      const b = x.getBoundingClientRect(), mx = b.left + b.width / 2 - a.left - a.width / 2, my = b.top + b.height / 2 - a.top - a.height / 2;
      const ahead = d[0] ? mx * d[0] : my * d[1]; if (ahead < 4) continue;
      const overlap = d[0] ? b.top < a.bottom && b.bottom > a.top : b.left < a.right && b.right > a.left; if (d[0] && !overlap) continue;
      const score = d[0] ? ahead : Math.max(0, d[1] > 0 ? b.top - a.bottom : a.top - b.bottom) * 3 + (overlap ? 0 : Math.abs(mx));
      if (score < low) { low = score; best = x; }
    }
    e.preventDefault(); if (!best) return;
    best.focus({ preventScroll: true }); if (!best.closest('#top')) best.scrollIntoView({ block: 'center', inline: 'center' });
  });
}

// ---- keeping up with the servers
async function refresh() {
  let s; try { s = await get('/api/status'); } catch { return; }
  if (WEB && native.src() && s.src !== native.src()) { native.forgetSrc(); return refresh(); }   // that server was removed meanwhile
  const first = !version, empty = !status.titles, news = s.version !== version, more = s.fresh - (status.fresh || 0); status = s; version = s.version;
  if (first || !news) return news;
  if (closePlayer) return; drawNav();
  if (empty || (location.pathname === '/' && scrollY < 200)) render(scrollY);
  else if (more > 0) say(`${more} new ${more === 1 ? 'upload' : 'uploads'}`, 'Show', () => nav('/recent'));
}
const loop = () => setTimeout(async () => { await refresh(); loop(); }, status.syncing ? 3000 : 60000);
for (const e of [$('#dock'), $('#search'), WIDE && $('#nav')]) lens(e);
panes(WIDE); if (WIDE) choices();
if (dock) drop(dock, (a) => { q.blur(); section(a.getAttribute('href')); });
// The opening, once each time the website is opened.
if (WEB && !sessionStorage.opened && !calm.matches) { sessionStorage.opened = 1; intro(getComputedStyle(document.documentElement).getPropertyValue('--bg').trim() || '#0c0f14', native.setting('introsound') === '1'); }
await refresh(); render(); loop(); setTimeout(chooser, 4500); addEventListener('online', () => { asked = false; setTimeout(chooser, 2500); }); addEventListener('pordaback', () => setTimeout(chooser, 1500)); if (WEB) pullable(main);
