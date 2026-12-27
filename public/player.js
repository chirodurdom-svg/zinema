// The video player. Plays browser-friendly files straight from the media server and everything else through /stream.
const ICON = {
  rotate: 'M10.200 1.800 22.200 13.800 13.800 22.200 1.800 10.200zM3.900 10.200l9.900 9.900 6.300-6.300-9.900-9.900zM15.500 1.200a9 9 0 0 1 7.300 7.300h-2a7 7 0 0 0-5.300-5.300zM8.500 22.800a9 9 0 0 1-7.300-7.3h2a7 7 0 0 0 5.300 5.300z',
  play: 'M7 4v16l13-8z', pause: 'M6 4h4v16H6zM14 4h4v16h-4z', back: 'M20 11H8l5-5-1.5-1.5L4 12l7.5 7.5L13 18l-5-5h12z',
  next: 'M5 4v16l11-8zM17 4h3v16h-3z', full: 'M4 4h6v2H6v4H4zM14 4h6v6h-2V6h-4zM4 14h2v4h4v2H4zM18 14h2v6h-6v-2h4z',
  vol: 'M4 9v6h4l5 5V4L8 9zM16 8.5a5 5 0 0 1 0 7M16 8v8a4.5 4.5 0 0 0 0-8z', mute: 'M4 9v6h4l5 5V4L8 9zM15 9l6 6-1.4 1.4-6-6zM21 9l-6 6 1.4 1.4 6-6z',
  lock: 'M7 10V7a5 5 0 0 1 10 0v3h2v11H5V10zm2 0h6V7a3 3 0 0 0-6 0z', pip: 'M2 4h20v16H2zm2 2v12h16V6zm8 5h7v6h-7z',
  sound: 'M11 4v16H9v-5H5V9h4V4zM14 8h2v8h-2zM18 5h2v14h-2z', gear: 'M4 6h9v2H4zM17 6h3v2h-3zM14 4h2v6h-2zM4 16h3v2H4zM11 16h9v2h-9zM8 14h2v6H8z',
  moon: 'M20 14.5A8 8 0 0 1 9.5 4a8 8 0 1 0 10.5 10.5z', list: 'M4 6h2v2H4zM8 6h12v2H8zM4 11h2v2H4zM8 11h12v2H8zM4 16h2v2H4zM8 16h12v2H8z', fit: 'M3 5h18v14H3zm2 2v10h14V7zm2 5 3-3v2h4V9l3 3-3 3v-2h-4v2z',
  dots: 'M12 3.500a2 2 0 1 0 0 4 2 2 0 0 0 0-4zM12 10a2 2 0 1 0 0 4 2 2 0 0 0 0-4zM12 16.500a2 2 0 1 0 0 4 2 2 0 0 0 0-4z', prev: 'M19 4v16L8 12zM4 4h3v16H4z', text: 'M3 5h18v14H3zm3 6v2h5v-2zm7 0v2h5v-2zm-7 4v2h8v-2zm10 0v2h2v-2z',
};
const icon = (n) => `<svg viewBox="0 0 24 24" aria-hidden="true"><path fill-rule="evenodd" d="${ICON[n]}"/></svg>`;
/** Ten seconds back or on: an arrow that turns that way, with the number inside. */
const turn = (n, on) => `<svg viewBox="0 0 24 24" aria-hidden="true"><path d="${on ? 'M12 5V1l5 5-5 5V7c-3.310 0-6 2.690-6 6s2.690 6 6 6 6-2.690 6-6h2c0 4.420-3.580 8-8 8s-8-3.580-8-8 3.580-8 8-8z' : 'M12 5V1L7 6l5 5V7c3.310 0 6 2.690 6 6s-2.690 6-6 6-6-2.690-6-6H4c0 4.420 3.580 8 8 8s8-3.580 8-8-3.580-8-8-8z'}"/><text x="12" y="15.500" text-anchor="middle">${n}</text></svg>`;
/** What was chosen for this film stays while its episodes change: size of the picture, speed, silence, sleep timer. */
let kept = {}, room = null, turned = false;   // turned: the player lies on its side, on a phone that cannot turn the screen itself
/** The film opens in the window as it is: whole screen or half of it. Its own button makes it fill the screen, from one episode to the next, and afterwards the window is as before. */
function enterRoom(native) { if (room) return; room = native || {}; if (native?.shell) native.act('play1'); }
export function leaveRoom() { if (!room) return; const n = room; room = null; kept = {}; turned = false; if (n.shell) n.act('play0'); else if (document.fullscreenElement) document.exitFullscreen().catch(() => {}); }
const esc = (s) => String(s ?? '').replace(/[&<>"]/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' })[c]);
const clock = (s) => { s = Math.max(0, Math.floor(s || 0)); const h = Math.floor(s / 3600), m = Math.floor(s / 60) % 60; return (h ? h + ':' + String(m).padStart(2, '0') : m) + ':' + String(s % 60).padStart(2, '0'); };
const get = async (u) => { const r = await fetch(u), j = await r.json(); if (!r.ok || j.error && !j.cats) throw new Error(j.error); return j; };
const names = new Intl.DisplayNames(['en'], { type: 'language' });
const lang = (c) => { if (!c || c === 'und') return ''; try { return names.of(c); } catch { return c; } };
const ANDROID = /Android/.test(navigator.userAgent), APPLE = /iPhone|iPad|iPod/.test(navigator.userAgent) || (/Macintosh/.test(navigator.userAgent) && navigator.maxTouchPoints > 1);
/** iPhones and iPads, with any browser, only play what they fetch by themselves: see lib/hls.mjs. */
const HLS = APPLE || !window.MediaSource;
// Phones with Android say that they know ten-bit pictures more often than they do: there only the usual kind is passed on as it is.
const HEVC = !window.MediaSource?.isTypeSupported('video/mp4; codecs="hvc1.2.4.L120.B0"') ? 0 : ANDROID ? 2 : 1;
/** A phone only lets a film start with sound right after a touch. So the picture box is made and started in that moment, and one box serves all episodes. */
let box = null;
export function touchStart() { if (matchMedia('(hover:hover)').matches) return; box ||= document.createElement('video'); box.playsInline = true; box.play().catch(() => {}); }
const pref = { get: (k) => { try { return localStorage.getItem('porda.' + k); } catch { return null; } }, set: (k, v) => { try { localStorage.setItem('porda.' + k, v); } catch {} } };

// Codec names for the MediaSource, read out of the start of the converted file.
function codecs(b) {
  const find = (n) => { const c = [...n].map((x) => x.charCodeAt(0)); for (let i = 0; i < b.length - 30; i++) if (b[i] === c[0] && b[i + 1] === c[1] && b[i + 2] === c[2] && b[i + 3] === c[3]) return i + 4; return -1; };
  const hex = (n) => n.toString(16).padStart(2, '0'), out = [];
  let p = find('avcC'); if (p > 0) out.push('avc1.' + hex(b[p + 1]) + hex(b[p + 2]) + hex(b[p + 3]));
  p = find('hvcC'); if (p > 0) {
    let flags = 0; const raw = ((b[p + 2] << 24) | (b[p + 3] << 16) | (b[p + 4] << 8) | b[p + 5]) >>> 0;
    for (let i = 0; i < 32; i++) if (raw & (1 << i)) flags += 2 ** (31 - i);
    const cons = [...b.slice(p + 6, p + 12)]; while (cons.length && !cons.at(-1)) cons.pop();
    out.push(['hvc1', ['', 'A', 'B', 'C'][b[p + 1] >> 6] + (b[p + 1] & 31), flags.toString(16), (b[p + 1] & 32 ? 'H' : 'L') + b[p + 12], ...cons.map((x) => x.toString(16))].join('.'));
  }
  if (find('mp4a') > 0) out.push('mp4a.40.2');
  return out.join(',');
}
const has = (b, name) => { const s = String.fromCharCode.apply(null, b.subarray(0, 60000)); return s.includes(name); };

const EPISODE = /^(Season \S+) (Episode .+)$/;
export function openPlayer(root, { item, file, start, onProgress, onClose, onNext, next, prev, files = [], onOpen, native }) {
  enterRoom(native); if (kept.id !== item.id) kept = { id: item.id }; const keep = kept;
  const set = (k) => native?.setting(k) ?? '', on = (k) => set(k) === '1', skip = +set('skip') || 10, FIT = [['contain', 'Best fit'], ['cover', 'Fill'], ['fill', 'Stretch']];
  root.hidden = false; root.className = turned ? 'turned' : ''; document.body.classList.add('watching');
  const MINI = !!native?.mini; if (MINI) root.classList.add('mini');
  const TURNS = !native?.shell && matchMedia('(pointer:coarse)').matches;
  root.innerHTML = `<video playsinline></video><div class="caption"></div><div class="spin"></div><button class="tapplay" data-a="play" aria-label="Play" hidden>${icon('play')}</button><div class="level" role="status" hidden></div><div class="vbar" role="status" hidden></div><label class="tip" hidden><span><b>Smart download</b><small>While you watch this series, the next episode downloads by itself.</small></span><input type="checkbox" hidden><i class="sw"></i></label>
  <div class="ui"><div class="ptop"><button class="ib" data-a="close" aria-label="Back">${icon('back')}</button><div class="pname"><b>${esc(item.title)}</b><span>${esc(item.show || item.n > 1 ? [file.group, file.label].filter(Boolean).join(', ') : item.year || '')}</span></div><button class="ib" data-a="more" aria-label="Speed and sound" title="Speed and sound">${icon('dots')}</button></div>
  <div class="pbot"><div class="seek" role="slider" tabindex="0" aria-label="Position"><i class="buf"></i><i class="now"></i><output></output><img class="peek" alt="" hidden></div>
  <div class="ctl"><div class="cr">${next || prev ? `<button class="ib" data-a="prev" aria-label="Previous episode" title="${prev ? 'Previous: ' + esc(prev.label) : ''}" ${prev ? '' : 'disabled'}>${icon('prev')}</button>` : ''}<button class="ib big" data-a="play" aria-label="Play or pause">${icon('play')}</button>${next || prev ? `<button class="ib" data-a="next" aria-label="Next episode" title="${next ? 'Next: ' + esc(next.label) : ''}" ${next ? '' : 'disabled'}>${icon('next')}</button>` : ''}</div>
  <div class="cl"><button class="ib" data-a="mute" aria-label="Mute">${icon('vol')}</button><input class="vol" type="range" min="0" max="1" step="0.05" aria-label="Volume"><span class="time"></span></div>
  <div class="cm"><button class="ib turn" data-a="b10" aria-label="Back ${skip} seconds">${turn(skip)}</button><button class="ib" data-a="lock" aria-label="Lock the controls" title="Lock the controls">${icon('lock')}</button><button class="ib turn" data-a="f10" aria-label="Forward ${skip} seconds">${turn(skip, true)}</button></div>
  <div class="ptools"><button class="ib" data-a="audio" aria-label="Audio language" title="Audio language">${icon('sound')}</button><button class="ib" data-a="subs" aria-label="Subtitles" title="Subtitles">${icon('text')}</button>${files.length > 1 ? `<button class="ib" data-a="eps" aria-label="Episodes" title="Episodes">${icon('list')}</button>` : ''}<button class="ib" data-a="sleep" aria-label="Sleep timer" title="Sleep timer">${icon('moon')}</button><button class="ib" data-a="size" aria-label="Screen size" title="Screen size">${icon('fit')}</button>${document.pictureInPictureEnabled ? `<button class="ib" data-a="pip" aria-label="Picture in picture" title="Picture in picture">${icon('pip')}</button>` : ''}${TURNS ? `<button class="ib" data-a="rotate" aria-label="Rotate the screen" title="Rotate the screen">${icon('rotate')}</button>` : ''}<button class="ib" data-a="full" aria-label="Full screen" title="Full screen">${icon('full')}</button></div></div></div></div>
  ${MINI ? `<div class="mbar"><button class="ib" data-a="return" aria-label="Back to the app" title="Back to the app">${icon('full')}</button><button class="ib" data-a="close" aria-label="Close" title="Close">&#10005;</button></div>` : ''}<div class="menu" hidden></div><button class="unlock" data-a="unlock">${icon('lock')} Unlock</button>`;
  if (box) { root.querySelector('video').replaceWith(box); box.setAttribute('playsinline', ''); box = null; }
  const $ = (s) => root.querySelector(s), v = $('video'), cap = $('.caption'), spin = $('.spin'), seekbar = $('.seek'), menu = $('.menu');
  let info, dur = 0, audio = 0, sub = '', cues = [], direct = false, force = false, job = 0, want = null, ctl = null, poll = 0, idle = 0, tries = 0, dead = false, blob = '', drag = null, saved = 0, locked = false, panel = '', shift = 0, sound = null, sleepAt = keep.sleepAt || 0, sleepEnd = !!keep.sleepEnd, own = null;
  // Up to 100% is the film as it is; what lies above, when Settings allows it, is made louder by the browser.
  const TOP = on('boost') && !HLS ? 1.5 : 1; let vol = Math.min(TOP, Math.max(0, +(pref.get('volume') ?? 1) || 0)), gain = Math.max(0, vol - 1);
  for (const [k, a] of [['bmute', 'mute'], ['bskip', 'b10'], ['bskip', 'f10'], ['baudio', 'audio'], ['bsubs', 'subs'], ['bpip', 'pip'], ['bsleep', 'sleep'], ['blist', 'eps']]) if (native && !on(k)) { const b = $(`[data-a=${a}]`); if (b) b.hidden = true; }
  v.volume = Math.min(1, vol); v.muted = !!keep.muted; $('.vol').max = TOP; $('.vol').value = vol;

  /** Voices up, music and effects down; and louder than the file. The browser may only touch sound that comes through our own server. */
  const level = () => Math.min(100, Math.max(10, +set('voicelevel') || 60));
  const needSound = () => !HLS && (on('nightsound') || gain > 0);
  function mixer() {
    if (!sound) { if (!needSound()) return; const c = new (window.AudioContext || window.webkitAudioContext)(), src = c.createMediaElementSource(v), low = c.createBiquadFilter(), high = c.createBiquadFilter(), mid = c.createBiquadFilter(), press = c.createDynamicsCompressor(), out = c.createGain(); low.type = 'lowshelf'; low.frequency.value = 220; high.type = 'highshelf'; high.frequency.value = 6500; mid.type = 'peaking'; mid.frequency.value = 1800; mid.Q.value = 0.6; [src, low, high, mid, press, out, c.destination].reduce((a, b) => (a.connect(b), b)); sound = { c, low, high, mid, press, out }; }
    const k = on('nightsound') ? level() / 60 : 0, s = sound, to = (p, v) => p.setTargetAtTime(v, s.c.currentTime, 0.04); s.c.resume?.(); to(s.low.gain, -11 * k); to(s.high.gain, -6 * k); to(s.mid.gain, 6 * k); to(s.press.threshold, k ? -12 - 18 * k : 0); to(s.press.ratio, 1 + 5 * k); to(s.press.knee, k ? 8 : 0); to(s.out.gain, (1 + 0.5 * k) * (1 + gain));
  }
  const pos = () => (want ?? v.currentTime);
  const ahead = (t) => { for (let i = 0; i < v.buffered.length; i++) if (v.buffered.start(i) - 0.3 <= t && v.buffered.end(i) > t) return v.buffered.end(i); return -1; };
  function fail(msg) { if (dead) return; spin.hidden = true; $('.still')?.remove(); $('.perr')?.remove(); root.insertAdjacentHTML('beforeend', `<div class="perr"><h2>This video would not play</h2><p>${esc(msg)}</p><div class="go"><button class="btn" data-a="retry">Try again</button><button class="btn" data-a="close">Go back</button></div></div>`); wake(); }

  /** While the film is fetched again (another sound, a jump further on) its last picture stays up, instead of black and a change of size. */
  function hold() {
    if ($('.still') || !v.videoWidth || v.readyState < 2) return;
    try { const c = document.createElement('canvas'), k = Math.min(1, 1280 / v.videoWidth); c.className = 'still'; c.width = Math.round(v.videoWidth * k); c.height = Math.round(v.videoHeight * k); c.getContext('2d').drawImage(v, 0, 0, c.width, c.height); c.style.objectFit = v.style.objectFit || 'contain'; v.after(c); } catch {}
  }
  const unhold = () => { if (want == null) $('.still')?.remove(); };
  async function load(t) {
    hold();
    const me = ++job; ctl?.abort(); ctl = new AbortController(); clearTimeout(poll); spin.hidden = false; $('.perr')?.remove();
    t = Math.max(0, dur ? Math.min(t, dur - 2) : t); want = t;
    const inner = sub.startsWith('e') ? +sub.slice(1) : -1;
    if (inner >= 0) cues = [];
    const playing = () => v.play().catch((e) => { if (e.name === 'NotAllowedError' && !dead) { $('.tapplay').hidden = false; spin.hidden = true; } });
    if (info.direct && audio === 0 && inner < 0 && !force && !(HLS && on('nightsound'))) {
      // Through our own server: only then may the browser work on the sound, so Clean voice comes and goes while the film runs.
      direct = true; v.src = /^https?:/.test(info.direct) && !HLS ? '/via/' + file.id : info.direct; mixer();
      v.onloadedmetadata = () => { if (me !== job) return; dur = v.duration || dur; v.currentTime = t; want = null; playing(); };
      return;
    }
    if (HLS) {
      direct = true; const sid = Math.random().toString(36).slice(2); if (inner >= 0) { fetch(`/api/words?id=${file.id}&s=${inner}&t=${t}&sid=${sid}`).catch(() => {}); pull(sid, t, me); }
      v.src = `/hls/${file.id}/${audio}/${sid}/${on('nightsound') ? level() : 0}/index.m3u8`; v.onloadedmetadata = () => { if (me !== job) return; if (t > 1) v.currentTime = t; want = null; playing(); }; playing(); return;
    }
    direct = false; v.onloadedmetadata = null; mixer();
    if (!window.MediaSource) return fail('This browser cannot play converted video. Use Chrome or Edge.');
    const flags = `hevc=${HEVC}${force ? '&x=1' : ''}`;
    const base = (await get(`/api/keyframe?id=${file.id}&t=${t}&${flags}`)).t; if (me !== job) return;
    const ms = new MediaSource(); URL.revokeObjectURL(blob); v.src = blob = URL.createObjectURL(ms);
    await new Promise((r) => ms.addEventListener('sourceopen', r, { once: true })); if (me !== job) return;
    if (dur) ms.duration = dur;
    const sid = Math.random().toString(36).slice(2);
    if (inner >= 0) pull(sid, base, me);
    await feed(ms, base, t, me, flags, inner, sid, playing);
  }

  async function feed(ms, base, t, me, flags, inner, sid, playing) {
    const r = await fetch(`/stream/${file.id}?t=${base}&a=${audio}&${flags}&sid=${sid}${inner >= 0 ? '&s=' + inner : ''}`, { signal: ctl.signal });
    if (!r.ok) throw new Error((await r.json()).error);
    const rd = r.body.getReader(); let head = new Uint8Array(0), sb = null, begun = false;
    const settle = () => new Promise((ok, no) => { if (!sb.updating) return ok(); sb.addEventListener('updateend', ok, { once: true }); sb.addEventListener('error', () => no(new Error('decode')), { once: true }); });
    const trim = async (keep) => { const e = v.currentTime - keep; if (sb.buffered.length && sb.buffered.start(0) < e - 5) { sb.remove(0, e); await settle(); } };
    for (;;) {
      const { value, done } = await rd.read().catch((e) => { if (e.name === 'AbortError') throw e; return { done: true }; }); if (me !== job) return rd.cancel().catch(() => {});
      if (done) break;
      let chunk = value;
      if (!sb) {
        const j = new Uint8Array(head.length + chunk.length); j.set(head); j.set(chunk, head.length); head = j;
        if (!has(head, 'moof')) continue;
        const type = `video/mp4; codecs="${codecs(head)}"`;
        if (!MediaSource.isTypeSupported(type)) { rd.cancel().catch(() => {}); if (force) throw new Error('The browser does not know this format: ' + type); force = true; return load(t); }
        sb = ms.addSourceBuffer(type); sb.timestampOffset = base; chunk = head;
      }
      for (let again = 0; ; again++) {
        try { sb.appendBuffer(chunk); await settle(); break; } catch (e) {
          if (me !== job) return;
          if (e.name !== 'QuotaExceededError' || again > 200) throw e;
          await trim(again ? 5 : 20); await new Promise((r) => setTimeout(r, 1000)); if (me !== job) return;   // memory full: wait until some of it was watched
        }
      }
      if (me !== job) return;
      if (!begun && sb.buffered.length && sb.buffered.end(sb.buffered.length - 1) > t + 0.5) { begun = true; tries = 0; v.currentTime = Math.max(t, sb.buffered.start(0) + 0.01); want = null; playing(); }
      while (me === job && begun && ahead(v.currentTime) - v.currentTime > (ANDROID ? 25 : 75)) { await trim(ANDROID ? 15 : 60); await new Promise((r) => setTimeout(r, 700)); }
      if (me !== job) return rd.cancel().catch(() => {});
    }
    const end = sb?.buffered.length ? sb.buffered.end(sb.buffered.length - 1) : 0;
    if (!sb || (dur && end < dur - 15)) {   // the stream broke off: play what is left, then go on from there
      if (++tries > 4) throw new Error('The media server stopped sending this file.');
      while (me === job && begun && end - v.currentTime > 4) await new Promise((r) => setTimeout(r, 500));
      if (me === job) return load(begun ? v.currentTime : t); return;
    }
    if (ms.readyState === 'open') ms.endOfStream();
  }

  const start_ = (t) => load(t).catch((e) => { if (e.name === 'AbortError' || dead) return; if (!force && !direct && e.message === 'decode') { force = true; return start_(t); } fail(e.message); });
  async function pull(sid, base, me) {
    let from = 0;
    const step = async () => {
      if (me !== job || dead) return;
      try { const j = await get(`/api/subs?id=${sid}&from=${from}`); from += j.cues.length; for (const [a, b, x] of j.cues) cues.push([a + base, b + base, x]); if (j.done && !j.cues.length) return; } catch {}
      if (me === job) poll = setTimeout(step, 1000);
    };
    step();
  }
  let hop = 0;
  function seek(t) {
    t = Math.max(0, Math.min(t, (dur || 1e9) - 1)); clearTimeout(hop);
    if (direct || (want == null && ahead(t) > 0)) { v.currentTime = t; return paint(); }
    want = t; spin.hidden = false; paint(); hop = setTimeout(() => start_(t), 250);
  }

  const LOOK = { size: { 75: 0.75, 100: 1, 133: 1.35, 175: 1.75 }, edge: { shadow: '0 0 5px #000,0 2px 3px #000,0 0 2px #000', outline: '1.5px 0 #000,-1.5px 0 #000,0 1.5px #000,0 -1.5px #000', none: 'none' } };
  function look() { if (!native) return; cap.style.setProperty('--size', LOOK.size[set('subsize')] || 1); cap.style.color = '#' + (set('subcolor') || 'FFFFFF'); cap.style.textShadow = LOOK.edge[set('subedge')] || LOOK.edge.shadow; cap.style.setProperty('--lift', ['0px', '6vh', '14vh'][set('subpos')] || '0px'); cap.dataset.back = set('subback'); }
  /** A subtitle file of the user's own: .srt or .vtt, only for this visit. */
  function ownSub() { const i = document.createElement('input'); i.type = 'file'; i.accept = '.srt,.vtt'; i.onchange = async () => { const f = i.files[0]; if (!f) return; const at = (x) => { const m = /(?:(\d+):)?(\d+):(\d+)[.,](\d+)/.exec(x); return m ? (+m[1] || 0) * 3600 + +m[2] * 60 + +m[3] + +m[4].padEnd(3, '0') / 1000 : 0; };
    const l = (await f.text()).replace(/\r/g, '').split(/\n\n+/).map((b) => { const x = b.split('\n'), n = x.findIndex((y) => y.includes('-->')); if (n < 0) return null; const [a, z] = x[n].split('-->'); return [at(a), at(z), x.slice(n + 1).join('\n')]; }).filter(Boolean); if (l.length) { own = { name: f.name, cues: l }; setSub('o'); drawMenu(); } }; i.click(); }
  async function setSub(k, reload = true) {
    const was = sub; sub = k; cues = []; cap.textContent = '';
    if (k === 'o') cues = own?.cues || [];
    if (k.startsWith('f')) { try { cues = await get('/api/subfile?id=' + k.slice(1)); } catch { sub = ''; } }
    if (reload && (k.startsWith('e') || (was.startsWith('e') && info.direct))) start_(pos());
  }
  function drawMenu() {
    const b = (g, k, on, label) => `<button data-${g}="${esc(k)}" class="${on ? 'on' : ''}">${esc(label)}</button>`;
    const nm = (s, i) => [lang(s.lang) || `Track ${i + 1}`, s.title && !/https?:|www\.|\.\w{2,3}$/i.test(s.title) && s.title.toLowerCase() !== lang(s.lang).toLowerCase() ? s.title : ''].filter(Boolean).join(', ') + (s.channels > 2 ? ' (surround)' : '');
    const number = (l) => l.map((x, i) => { const same = l.filter((y) => y === x).length > 1; return same ? `${x} ${l.slice(0, i + 1).filter((y) => y === x).length}` : x; }), an = number(info.audio.map(nm)), sn = number(info.subs.map(nm));
    
    menu.innerHTML = panel === 'audio' ? '<h3>Audio</h3>' + (info.audio.map((s, i) => b('au', i, i === audio, an[i])).join('') || '<h3>This file has no sound</h3>')
      : panel === 'subs' ? '<h3>Subtitles</h3>' + b('su', '', !sub, 'Off') + info.subs.map((s, i) => b('su', 'e' + i, sub === 'e' + i, sn[i])).join('') + (file.subs || []).map((s) => b('su', 'f' + s.id, sub === 'f' + s.id, s.name)).join('') + (own ? b('su', 'o', sub === 'o', own.name) : '') + b('own', '1', false, 'Add a subtitle file…')
        + (!info.subs.length && !file.subs?.length && !own ? '<h3>This file has no text subtitles</h3>' : '<h3>Text size</h3>' + [['75', 'Small'], ['100', 'Normal'], ['133', 'Large'], ['175', 'Very large']].map(([k, n]) => b('sz', k, (set('subsize') || '100') === k, n)).join('')
        + `<h3>Timing: ${shift ? Math.abs(shift).toFixed(1) + ' s ' + (shift > 0 ? 'later' : 'earlier') : 'as in the file'}</h3>` + b('sh', '-0.5', false, 'Show 0.5 s earlier') + b('sh', '0.5', false, 'Show 0.5 s later'))
      : panel === 'eps' ? (() => { let g = null, h = ''; const short = (f) => EPISODE.exec(f.label)?.[2] || f.label, wide = files.some((f) => short(f).length > 16); for (const f of files) { if (f.group !== g) { h += `${g === null ? '' : '</div>'}${f.group ? `<h3>${esc(f.group)}</h3>` : ''}<div class="pgrid ${wide ? 'one' : ''}">`; g = f.group; } h += b('ep', f.id, f.id === file.id, short(f)); } return h + '</div>'; })()
      : panel === 'sleep' ? `<h3>Sleep timer${sleepAt ? `: ${Math.ceil((sleepAt - Date.now()) / 6e4)} min left` : ''}</h3>` + b('zz', '0', !sleepAt && !sleepEnd, 'Off') + [15, 30, 60].map((m) => b('zz', m, false, `In ${m} minutes`)).join('') + b('zz', 'end', sleepEnd, next ? 'At the end of this episode' : 'At the end of this video')
      : `<h3>Speed</h3><div class="speed"><output class="spv">${v.playbackRate}×</output><div><button data-st="-0.05" aria-label="Slower">−</button><input type="range" class="spr" min="0.25" max="2" step="0.05" value="${v.playbackRate}" aria-label="Speed"><button data-st="0.05" aria-label="Faster">+</button></div><p>${[0.5, 1, 1.25, 1.5, 2].map((x) => b('sp', x, Math.abs(v.playbackRate - x) < 0.01, x + '×')).join('')}</p></div>`
        + (item.show && native?.shell && !native.kid() ? `<h3>This series</h3><button data-sm="1" class="cvrow" role="switch" aria-checked="${native.track(item.id, 'm') === '1'}"><span>Smart download</span><i class="sw ${native.track(item.id, 'm') === '1' ? 'yes' : ''}"></i></button>` : '') + '<h3>Sound</h3>' + `<button data-cv="1" class="cvrow" role="switch" aria-checked="${on('nightsound')}"><span>Clean voice</span><i class="sw ${on('nightsound') ? 'yes' : ''}"></i></button>` + (on('nightsound') ? `<div class="speed voice"><h3>Strength: <span class="vcl">${level()}%</span></h3><div><button data-vs="-10" aria-label="Weaker">−</button><input type="range" class="spr vcr" min="10" max="100" step="10" value="${level()}" aria-label="Clean voice strength"><button data-vs="10" aria-label="Stronger">+</button></div></div>` : '');
  }

  function paint() {
    if (dead) return;
    const p = drag ?? pos(), pct = (x) => (dur ? Math.min(100, (x / dur) * 100) : 0) + '%';
    $('.now').style.width = pct(p); $('.buf').style.width = pct(Math.max(p, ahead(p)));
    $('.time').textContent = `${clock(p)} / ${set('timeleft') === '1' ? '−' + clock(dur - p) : clock(dur)}`; if (sleepAt && Date.now() > sleepAt) { keep.sleepAt = sleepAt = 0; v.pause(); note('Sleep timer: good night'); } seekbar.setAttribute('aria-valuetext', clock(p)); seekbar.setAttribute('aria-valuenow', Math.round(p)); seekbar.setAttribute('aria-valuemax', Math.round(dur));
    const t = v.currentTime, on = sub && want == null ? cues.filter((c) => c[0] + shift <= t && c[1] + shift > t).map((c) => c[2].replace(/<[^>]+>|\{[^}]*\}/g, '').replace(/&nbsp;/g, ' ').replace(/&lt;/g, '<').replace(/&gt;/g, '>').replace(/&amp;/g, '&')) : [];
    const text = [...new Set(on)].join('\n'); if (cap.textContent !== text) cap.textContent = text;
  }
  const report = () => { if (want == null && v.currentTime > 5) { saved = Date.now(); onProgress(v.currentTime, dur); } };
  function wake() { root.classList.remove('idle'); clearTimeout(idle); idle = setTimeout(() => { if (!v.paused && menu.hidden && drag == null) root.classList.add('idle'); }, 2800); }
  let levelOff = 0, barOff = 0, rolled = 0;
  /** The bar at the right edge, for a moment. */
  function showVolume() {
    const l = $('.vbar'), p = v.muted ? 0 : Math.round(vol * 100);
    l.innerHTML = `<span>${p}%</span><i class="${p > 100 ? 'hot' : ''}"><b style="height:${p / TOP}%"></b>${TOP > 1 ? '<u></u>' : ''}</i>${icon(p ? 'vol' : 'mute')}`; l.hidden = false;
    clearTimeout(barOff); barOff = setTimeout(() => { l.hidden = true; }, 1300);
  }
  function setVolume(x) {
    vol = Math.round(Math.max(0, Math.min(TOP, x)) * 100) / 100; if (vol) v.muted = keep.muted = false; v.volume = Math.min(1, vol); pref.set('volume', vol); $('.vol').value = vol; paintVolume();
    const g = Math.max(0, vol - 1); if (g !== gain) { gain = g; if (info) mixer(); }
  }
  const paintVolume = () => { $('[data-a=mute]').innerHTML = icon(v.muted || !vol ? 'mute' : 'vol'); };
  function volume(step) { setVolume(vol + step); showVolume(); }
  // One notch of the wheel is 5%. A touchpad sends many small moves, so they are added up first.
  root.onwheel = (e) => {
    if (MINI) { e.preventDefault(); return native.pip('size', Math.min(1.15, Math.max(0.87, Math.exp(-e.deltaY * (e.ctrlKey ? 0.01 : 0.0006))))); }
    if (e.ctrlKey || e.target.closest('.menu')) return;
    e.preventDefault(); if (locked) return wake();
    const d = e.deltaMode ? e.deltaY * 40 : e.deltaY; if (d * rolled < 0) rolled = 0; rolled += d;
    const n = Math.min(3, Math.floor(Math.abs(rolled) / 50)); if (!n) return;
    const notch = Math.abs(d) >= 50 ? 1 : n; volume(-Math.sign(rolled) * 0.05 * notch); rolled = 0;
  };
  function note(t) { const l = $('.level'); l.innerHTML = `<span class="say">${esc(t)}</span>`; l.hidden = false; clearTimeout(levelOff); levelOff = setTimeout(() => { l.hidden = true; }, 1600); }
  const rate = (x) => { x = keep.rate = Math.round(Math.min(2, Math.max(0.25, x)) * 20) / 20; v.playbackRate = v.defaultPlaybackRate = x; const o = $('.spv'); if (o) { o.textContent = x + '×'; $('.spr').value = x; menu.querySelectorAll('[data-sp]').forEach((b) => b.classList.toggle('on', Math.abs(+b.dataset.sp - x) < 0.01)); } };
  const toggle = () => (v.paused ? v.play().catch(() => {}) : v.pause());
  const full = () => MINI ? 0 : (!document.documentElement.requestFullscreen && v.webkitEnterFullscreen ? v.webkitEnterFullscreen() : native?.shell ? native.act('togglefull') : document.fullscreenElement ? document.exitFullscreen() : document.documentElement.requestFullscreen?.().then(() => screen.orientation?.lock?.('landscape')).catch(() => {}));
  // Turn the screen itself where the browser allows it (Android); elsewhere (iPhone) the player is laid on its side.
  const lie = (is) => { turned = is; root.classList.toggle('turned', is); };
  async function rotate() {
    if (turned) return lie(false);
    try {
      if (!document.fullscreenElement) await document.documentElement.requestFullscreen();
      const want = screen.orientation.type.startsWith('portrait') ? 'landscape' : 'portrait';
      await screen.orientation.lock(want);
      // Some browsers say yes and turn nothing: then the player is laid on its side all the same.
      await new Promise((r) => setTimeout(r, 700)); if (!screen.orientation.type.startsWith(want)) lie(true);
    } catch { lie(true); }
  }
  const sideways = matchMedia('(orientation:landscape)'), upright = () => { if (sideways.matches) lie(false); };
  sideways.addEventListener?.('change', upright);
  /** The bar keeps to one line on any screen: first with the lock in the very middle, then wherever there is room, then with smaller buttons; only a narrow screen gets a second line. */
  function fit() {
    const bar = $('.ctl'); if (!bar || !bar.clientWidth) return;
    const wide = (q) => $(q).offsetWidth, room = () => { const c = getComputedStyle(bar); return bar.clientWidth - parseFloat(c.paddingLeft) - parseFloat(c.paddingRight); };
    const sides = () => [wide('.cr') + wide('.cl') + 8, wide('.cm'), wide('.ptools')];
    bar.className = 'ctl'; let [a, m, r] = sides(), w = room();
    if ((w - m) / 2 >= Math.max(a, r) + 8) bar.classList.add('centre');
    else if (a + m + r + 24 > w) { bar.classList.add('tight'); [a, m, r] = sides(); if (a + m + r + 16 > room()) { bar.classList.add('tiny'); [a, m, r] = sides(); if (a + m + r + 16 > room()) bar.className = 'ctl tight two'; } }
    root.style.setProperty('--low', $('.pbot').offsetHeight + 'px');
  }
  // Watched: the size of the player, and of the parts whose width changes when the film's length is known.
  const watch = window.ResizeObserver ? new ResizeObserver(() => fit()) : null;
  for (const q of ['.pbot', '.cl', '.cr', '.cm', '.ptools']) watch?.observe($(q));
  /** From the keyboard: the film moves, the controls stay hidden. */
  const hop10 = (by) => { seek(pos() + by); note(`${by < 0 ? '−' : '+'}${Math.abs(by)} s   ${clock(pos())}`); };
  const act = { rotate, play: toggle, b10: () => seek(pos() - skip), f10: () => seek(pos() + skip), eps: () => show('eps'), sleep: () => show('sleep'), size: () => { const n = (FIT.findIndex((x) => x[0] === (v.style.objectFit || 'contain')) + 1) % 3; v.style.objectFit = keep.fit = FIT[n][0]; note(FIT[n][1]); }, mute: () => { v.muted = keep.muted = !v.muted; paintVolume(); }, full, close: () => onClose(), next: () => next && onNext(), prev: () => { if (prev) { report(); onOpen(prev.id); } }, retry: () => { tries = 0; info ? start_(pos()) : boot(); }, 
    audio: () => show('audio'), subs: () => show('subs'), more: () => show('more'), pip: () => { if (native?.shell) { report(); native.pip('open', { url: `/watch/${item.id}/${file.id}`, ratio: v.videoWidth / v.videoHeight }); return onClose(); } (document.pictureInPictureElement ? document.exitPictureInPicture() : v.requestPictureInPicture()).catch(() => {}); },
    return: () => { report(); native.pip('back', `/watch/${item.id}/${file.id}`); },
    lock: () => { locked = true; menu.hidden = true; root.classList.add('locked'); wake(); }, unlock: () => { locked = false; root.classList.remove('locked'); wake(); } };
  function show(p) { menu.hidden = !info || (!menu.hidden && panel === p); panel = p; menu.classList.toggle('high', p === 'more'); if (!menu.hidden) { drawMenu(); if (p === 'eps') menu.querySelector('.on')?.scrollIntoView({ block: 'center' }); } }
  look(); if (keep.rate) v.playbackRate = v.defaultPlaybackRate = keep.rate; v.style.objectFit = keep.fit || 'contain';

  v.ontimeupdate = () => { paint(); if (Date.now() - saved > 8000) report(); };
  v.onprogress = paint; v.onwaiting = () => { spin.hidden = false; }; v.onseeked = () => unhold(); v.onplaying = v.oncanplay = () => { unhold(); if (want == null) spin.hidden = true; if (!v.paused) $('.tapplay').hidden = true; };
  const pop = (b) => { b.classList.remove('hit'); void b.offsetWidth; b.classList.add('hit'); };
  v.onplay = v.onpause = () => { const b = $('.ctl [data-a=play]'), shape = icon(v.paused ? 'play' : 'pause'); if (b.dataset.shape !== shape) { b.innerHTML = shape; if (b.dataset.shape) pop(b); b.dataset.shape = shape; } if (v.paused) report(); if (!root.classList.contains('idle')) wake(); };
  paintVolume();
  v.onended = () => { onProgress(dur, dur); if (sleepEnd) { sleepEnd = false; return onClose(); } if (next && (!native || on('autonext'))) onNext(); else wake(); };
  v.onerror = () => { if (dead || !v.error || !v.src) return; if (!force) { force = true; start_(pos()); } else fail('The file may be damaged, or the media server did not answer.'); };
  const voice = (x) => { native?.set('voicelevel', String(Math.min(100, Math.max(10, x)))); const o = $('.vcl'); if (o) { o.textContent = level() + '%'; $('.vcr').value = level(); } mixer(); };
  menu.oninput = (e) => { if (e.target.classList.contains('vcr')) { voice(+e.target.value); wake(); } else if (e.target.className === 'spr') { rate(+e.target.value); wake(); } };
  $('.vol').oninput = (e) => setVolume(+e.target.value); $('.vol').onchange = (e) => e.target.blur();
  // The browser also says "moved" when only the page below the pointer changed.
  let mx = -1, my = -1; root.onmousemove = (e) => { if (e.screenX === mx && e.screenY === my) return; mx = e.screenX; my = e.screenY; wake(); };
  // With a finger the first touch shows the controls and the next one hides them; twice on a side goes ten seconds back or on.
  let finger = 0, asleep = false, tapAt = 0; root.ontouchstart = () => { finger = Date.now(); asleep = root.classList.contains('idle'); if (asleep) wake(); };
  function tap(e) {
    const now = Date.now(), x = turned ? e.clientY / innerHeight : e.clientX / innerWidth; if (now - tapAt < 320 && (x < 0.38 || x > 0.62)) { tapAt = now; return hop10(x < 0.5 ? -skip : skip); } tapAt = now;
    if (!menu.hidden) menu.hidden = true; else if (asleep || v.paused) wake(); else { clearTimeout(idle); root.classList.add('idle'); }
  }
  root.onclick = (e) => {
    const b = e.target.closest('button'); if (b && e.detail) b.blur();   // or the space bar would press it again
    if (locked && !['unlock', 'retry', 'close'].includes(b?.dataset.a)) return wake();
    if (b?.dataset.a) return act[b.dataset.a]();
    if (b?.dataset.au) { audio = +b.dataset.au; pref.set('audio', info.audio[audio].lang || ''); native?.track(item.id, 'a', info.audio[audio].lang || ''); start_(pos()); return drawMenu(); }
    if (b?.dataset.own) return ownSub();
    if (b?.dataset.ep) { menu.hidden = true; return b.dataset.ep === file.id ? 0 : (report(), onOpen(b.dataset.ep)); }
    if (b?.dataset.zz) { const z = b.dataset.zz; keep.sleepEnd = sleepEnd = z === 'end'; keep.sleepAt = sleepAt = +z ? Date.now() + z * 6e4 : 0; note(sleepEnd ? 'Stops at the end' : sleepAt ? `Stops in ${z} minutes` : 'Sleep timer off'); return drawMenu(); }
    if (b?.dataset.vs) return voice(level() + +b.dataset.vs);
    if (b?.dataset.st) return rate(v.playbackRate + +b.dataset.st);
    if (b?.dataset.sm) { native.track(item.id, 'm', native.track(item.id, 'm') === '1' ? '0' : '1'); return drawMenu(); }
    if (b?.dataset.cv) { native?.set('nightsound', on('nightsound') ? '0' : '1'); if (HLS) start_(pos()); else mixer(); return drawMenu(); }
    if (b && 'su' in b.dataset) { native?.track(item.id, 's', b.dataset.su); pref.set('sub', b.dataset.su ? (info.subs[+b.dataset.su.slice(1)]?.lang || 'eng') : ''); setSub(b.dataset.su); return drawMenu(); }
    if (b?.dataset.sz) { native?.set('subsize', b.dataset.sz); look(); return drawMenu(); }
    if (b?.dataset.sh) { shift = Math.round((shift + +b.dataset.sh) * 10) / 10; paint(); return drawMenu(); }
    if (b?.dataset.sp) return rate(+b.dataset.sp);
    if (e.target === v || e.target.classList.contains('ui')) { if (Date.now() - finger < 900) return tap(e); if (!menu.hidden) menu.hidden = true; else toggle(); }
  };
  root.ondblclick = (e) => { if (Date.now() - finger > 900 && !locked && (e.target === v || e.target.classList.contains('ui'))) full(); };
  // While the bar is being pulled: where the finger is, and how far from where it started.
  let grabbed = 0;
  const scrub = (t) => { note(`${clock(t)}   ${t < grabbed ? '−' : '+'}${clock(Math.abs(t - grabbed))}`); clearTimeout(levelOff); };
  const at = (e) => { const r = seekbar.getBoundingClientRect(); return Math.max(0, Math.min(1, turned ? (e.clientY - r.top) / r.height : (e.clientX - r.left) / r.width)) * dur; };
  // A small picture of the place under the pointer. One is made at a time; the newest place comes next.
  const shots = new Map(); let wantShot = -1, making = false, over = false; const peek = $('.peek');
  const showShot = (k) => { const u = shots.get(k); if (u && over) { peek.src = u; peek.hidden = false; } };
  async function make() { if (making || wantShot < 0) return; const k = wantShot; wantShot = -1; if (shots.has(k)) return showShot(k); making = true; try { const r = await fetch(`/peek/${file.id}?t=${k}`); if (r.ok && !dead) { shots.set(k, URL.createObjectURL(await r.blob())); if (wantShot < 0) showShot(k); } } catch {} making = false; if (wantShot >= 0 && !dead) make(); }
  const look2 = (e, t) => { if (!dur || (native && !on('preview'))) return; over = true; const w = 208, r = seekbar.getBoundingClientRect(), x = Math.max(w / 2 - 6, Math.min(r.width - w / 2 + 6, (t / dur) * r.width)); peek.style.left = x + 'px'; const step = dur > 3600 ? 20 : dur > 900 ? 10 : 5; wantShot = Math.min(Math.floor(dur) - 1, Math.round(t / step) * step); if (shots.has(wantShot)) { showShot(wantShot); wantShot = -1; } else make(); };
  seekbar.onpointerleave = () => { if (drag == null) { over = false; wantShot = -1; peek.hidden = true; } };
  seekbar.onpointermove = (e) => { const o = $('output'), t = at(e); look2(e, t); o.textContent = clock(t); o.style.left = (dur ? (t / dur) * 100 : 0) + '%'; if (drag != null) { drag = t; scrub(t); paint(); } };
  seekbar.onpointerdown = (e) => { seekbar.setPointerCapture(e.pointerId); grabbed = pos(); drag = at(e); scrub(drag); paint(); };
  seekbar.onpointerup = () => { over = false; peek.hidden = true; if (drag != null) { const t = drag; drag = null; seek(t); levelOff = setTimeout(() => { $('.level').hidden = true; }, 700); } };
  const keys = (e) => {
    if (e.ctrlKey || e.metaKey || e.altKey || e.target.type === 'range') return;
    if (locked) { if (!e.target.closest?.('.unlock')) e.preventDefault(); return wake(); }
    const k = e.key.toLowerCase(), onButton = e.target.closest?.('button');
    if (k === 'tab') return wake();
    const f = { ' ': onButton ? null : toggle, k: toggle, arrowleft: () => hop10(-skip), arrowright: () => hop10(skip), j: () => hop10(-skip), l: () => hop10(skip), f: full, m: () => { act.mute(); showVolume(); }, n: next && onNext, p: prev && act.prev, arrowup: () => volume(0.05), arrowdown: () => volume(-0.05), escape: () => { if (!menu.hidden) menu.hidden = true; else if (!document.fullscreenElement) onClose(); } }[k];
    if (f) { e.preventDefault(); f(); }
  };
  document.addEventListener('keydown', keys);

  async function boot() {
    try {
      info = await get('/api/info?id=' + file.id); if (dead) return; dur = info.duration;
      const mine = native?.track(item.id, 's'), al = native?.track(item.id, 'a') ?? pref.get('audio'), sl = on('suboff') && mine === undefined ? '' : pref.get('sub');
      audio = Math.max(0, al ? info.audio.findIndex((s) => s.lang === al) : info.audio.findIndex((s) => s.def));
      if (mine !== undefined && !/^o/.test(mine)) { if (mine.startsWith('e') ? info.subs[+mine.slice(1)] : !mine) sub = mine; } else if (sl) { const i = info.subs.findIndex((s) => s.lang === sl); if (i >= 0) sub = 'e' + i; else if (file.subs?.length) await setSub('f' + file.subs[0].id, false); }
      start_(start || 0);
    } catch (e) { fail(e.message); }
  }
  boot(); wake(); paint();
  // The small window: pulled by its picture, made larger or smaller with two fingers or the wheel.
  if (MINI) {
    const touches = new Map(); let held = null, apart = 0, pulled = false;
    const gap = () => { const [a, b] = [...touches.values()]; return Math.hypot(a.x - b.x, a.y - b.y); };
    root.onpointerdown = (e) => { if (e.button || e.target.closest('button,.seek,input')) return; touches.set(e.pointerId, { x: e.screenX, y: e.screenY }); pulled = false; held = { x: e.screenX, y: e.screenY }; if (touches.size === 2) apart = gap(); };
    root.onpointermove = (e) => {
      if (!touches.has(e.pointerId)) return; touches.set(e.pointerId, { x: e.screenX, y: e.screenY });
      if (touches.size === 2) { const now = gap(); if (apart > 0 && Math.abs(now - apart) > 4) { native.pip('size', now / apart); apart = now; pulled = true; } return; }
      const x = e.screenX - held.x, y = e.screenY - held.y; if (!pulled && Math.hypot(x, y) < 5) return; if (!pulled) root.setPointerCapture(e.pointerId); pulled = true; held = { x: e.screenX, y: e.screenY }; native.pip('move', { x, y });
    };
    root.onpointerup = root.onpointercancel = (e) => { touches.delete(e.pointerId); apart = 0; };
    root.addEventListener('click', (e) => { if (pulled) { pulled = false; e.stopPropagation(); e.preventDefault(); } }, true);
  }
  const tick = setInterval(paint, 200);
  // Some phones take a film and then show nothing, without a word. When it stands still although there is enough of it, the server makes a plainer one.
  let stood = 0, was = -1; const guard = setInterval(() => { if (v.paused || want != null || document.hidden || HLS || direct || ahead(v.currentTime) - v.currentTime < 4 || v.currentTime !== was) { stood = 0; was = v.currentTime; return; } if (++stood === 7 && !force) { force = true; start_(v.currentTime); } }, 1000);
  // Smart download: for a series it is on for, the next episode is fetched. Asked again until it is in the line.
  let watched = 0, told = false; const smart = item.show && native?.shell ? setInterval(() => {
    // Half a minute of watching after it is switched on: switched off within that, nothing is fetched.
    if (native.track(item.id, 'm') !== '1') { watched = 0; return; } if (v.paused || want != null || ++watched < 30 || watched % 10 !== 0) return; const r = native.smart(item.id, file.id, next?.id); if (r === 'yes' && !told) { told = true; note('Next episode is downloading'); }
  }, 1000) : 0;
  const tip = $('.tip'); let tipOff = 0;
  if (smart && native.track(item.id, 'm') === undefined && !keep.tipped && !native.kid()) {
    v.addEventListener('playing', () => { if (dead || keep.tipped || locked) return; keep.tipped = true; native.track(item.id, 'm', '0'); tip.hidden = false; tipOff = setTimeout(() => { tip.hidden = true; }, 3500); });
    tip.onclick = (e) => e.stopPropagation(); $('.tip input').onchange = (e) => { native.track(item.id, 'm', e.target.checked ? '1' : '0'); $('.tip .sw').classList.toggle('yes', e.target.checked); clearTimeout(tipOff); tipOff = setTimeout(() => { tip.hidden = true; }, 1600); };
  }
  return () => { watch?.disconnect(); sideways.removeEventListener?.('change', upright); report(); dead = true; job++; ctl?.abort(); clearInterval(tick); clearInterval(guard); clearInterval(smart); clearTimeout(tipOff); clearTimeout(poll); clearTimeout(idle); clearTimeout(hop); clearTimeout(levelOff); clearTimeout(barOff); for (const u of shots.values()) URL.revokeObjectURL(u); root.onwheel = null; menu.oninput = null; sound?.c.close().catch(() => {}); document.removeEventListener('keydown', keys); v.onerror = v.onplay = v.onpause = v.onended = v.ontimeupdate = v.onloadedmetadata = null; v.removeAttribute('src'); v.load(); if (!sound && !matchMedia('(hover:hover)').matches) box = v; URL.revokeObjectURL(blob); root.hidden = true; root.innerHTML = ''; document.body.classList.remove('watching'); };
}
export { esc, get, clock };
