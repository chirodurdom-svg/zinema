// The video player. Plays browser-friendly files straight from the media server and everything else through /stream.
const ICON = {
  play: 'M7 4v16l13-8z', pause: 'M6 4h4v16H6zM14 4h4v16h-4z', back: 'M20 11H8l5-5-1.5-1.5L4 12l7.5 7.5L13 18l-5-5h12z',
  next: 'M5 4v16l11-8zM17 4h3v16h-3z', full: 'M4 4h6v2H6v4H4zM14 4h6v6h-2V6h-4zM4 14h2v4h4v2H4zM18 14h2v6h-6v-2h4z',
  vol: 'M4 9v6h4l5 5V4L8 9zM16 8.5a5 5 0 0 1 0 7M16 8v8a4.5 4.5 0 0 0 0-8z', mute: 'M4 9v6h4l5 5V4L8 9zM15 9l6 6-1.4 1.4-6-6zM21 9l-6 6 1.4 1.4 6-6z',
  lock: 'M7 10V7a5 5 0 0 1 10 0v3h2v11H5V10zm2 0h6V7a3 3 0 0 0-6 0z', pip: 'M2 4h20v16H2zm2 2v12h16V6zm8 5h7v6h-7z',
  sound: 'M11 4v16H9v-5H5V9h4V4zM14 8h2v8h-2zM18 5h2v14h-2z', gear: 'M4 6h9v2H4zM17 6h3v2h-3zM14 4h2v6h-2zM4 16h3v2H4zM11 16h9v2h-9zM8 14h2v6H8z',
  text: 'M3 5h18v14H3zm3 6v2h5v-2zm7 0v2h5v-2zm-7 4v2h8v-2zm10 0v2h2v-2z',
};
const icon = (n) => `<svg viewBox="0 0 24 24" aria-hidden="true"><path fill-rule="evenodd" d="${ICON[n]}"/></svg>`;
const esc = (s) => String(s ?? '').replace(/[&<>"]/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' })[c]);
const clock = (s) => { s = Math.max(0, Math.floor(s || 0)); const h = Math.floor(s / 3600), m = Math.floor(s / 60) % 60; return (h ? h + ':' + String(m).padStart(2, '0') : m) + ':' + String(s % 60).padStart(2, '0'); };
const get = async (u) => { const r = await fetch(u), j = await r.json(); if (!r.ok || j.error && !j.cats) throw new Error(j.error); return j; };
const names = new Intl.DisplayNames(['en'], { type: 'language' });
const lang = (c) => { if (!c || c === 'und') return ''; try { return names.of(c); } catch { return c; } };
const HEVC = !!window.MediaSource?.isTypeSupported('video/mp4; codecs="hvc1.2.4.L120.B0"');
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

export function openPlayer(root, { item, file, start, onProgress, onClose, onNext, next }) {
  root.hidden = false; root.className = ''; document.body.classList.add('watching');
  root.innerHTML = `<video playsinline></video><div class="caption"></div><div class="spin"></div><div class="level" role="status" hidden></div>
  <div class="ui"><div class="ptop"><button class="ib" data-a="close" aria-label="Back">${icon('back')}</button><div><b>${esc(item.title)}</b><span>${esc(item.show || item.n > 1 ? [file.group, file.label].filter(Boolean).join(', ') : item.year || '')}</span></div></div>
  <div class="pbot"><div class="seek" role="slider" tabindex="0" aria-label="Position"><i class="buf"></i><i class="now"></i><output></output></div>
  <div class="ctl"><button class="ib" data-a="play" aria-label="Play or pause">${icon('play')}</button><button class="ib" data-a="b10" aria-label="Back 10 seconds">−10</button><button class="ib" data-a="f10" aria-label="Forward 10 seconds">+10</button>
  <button class="ib" data-a="mute" aria-label="Mute">${icon('vol')}</button><input type="range" min="0" max="1" step="0.05" aria-label="Volume"><span class="time"></span>
  ${next ? `<button class="ib" data-a="next" aria-label="Next episode" title="Next: ${esc(next.label)}">${icon('next')}</button>` : ''}<button class="ib" data-a="audio" aria-label="Audio language" title="Audio language">${icon('sound')}</button><button class="ib" data-a="subs" aria-label="Subtitles" title="Subtitles">${icon('text')}</button><button class="ib" data-a="more" aria-label="Speed and picture" title="Speed and picture">${icon('gear')}</button>${document.pictureInPictureEnabled ? `<button class="ib" data-a="pip" aria-label="Picture in picture" title="Picture in picture">${icon('pip')}</button>` : ''}<button class="ib" data-a="lock" aria-label="Lock the controls" title="Lock the controls">${icon('lock')}</button><button class="ib" data-a="full" aria-label="Full screen">${icon('full')}</button></div></div></div>
  <div class="menu" hidden></div><button class="unlock" data-a="unlock">${icon('lock')} Unlock</button>`;
  const $ = (s) => root.querySelector(s), v = $('video'), cap = $('.caption'), spin = $('.spin'), seekbar = $('.seek'), menu = $('.menu');
  let info, dur = 0, audio = 0, sub = '', cues = [], direct = false, force = false, job = 0, want = null, ctl = null, poll = 0, idle = 0, tries = 0, dead = false, blob = '', drag = null, saved = 0, locked = false, panel = '', shift = 0;
  v.volume = +(pref.get('volume') ?? 1); $('input').value = v.volume;

  const pos = () => (want ?? v.currentTime);
  const ahead = (t) => { for (let i = 0; i < v.buffered.length; i++) if (v.buffered.start(i) - 0.3 <= t && v.buffered.end(i) > t) return v.buffered.end(i); return -1; };
  function fail(msg) { if (dead) return; spin.hidden = true; $('.perr')?.remove(); root.insertAdjacentHTML('beforeend', `<div class="perr"><h2>This video would not play</h2><p>${esc(msg)}</p><div class="go"><button class="btn" data-a="retry">Try again</button><button class="btn" data-a="close">Go back</button></div></div>`); wake(); }

  async function load(t) {
    const me = ++job; ctl?.abort(); ctl = new AbortController(); clearTimeout(poll); spin.hidden = false; $('.perr')?.remove();
    t = Math.max(0, dur ? Math.min(t, dur - 2) : t); want = t;
    const inner = sub.startsWith('e') ? +sub.slice(1) : -1;
    if (inner >= 0) cues = [];
    const playing = () => v.play().catch(() => {});
    if (info.direct && audio === 0 && inner < 0 && !force) {
      direct = true; v.src = info.direct;
      v.onloadedmetadata = () => { if (me !== job) return; dur = v.duration || dur; v.currentTime = t; want = null; playing(); };
      return;
    }
    direct = false; v.onloadedmetadata = null;
    if (!window.MediaSource) return fail('This browser cannot play converted video. Use Chrome or Edge.');
    const flags = `hevc=${HEVC ? 1 : 0}${force ? '&x=1' : ''}`;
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
      while (me === job && begun && ahead(v.currentTime) - v.currentTime > 75) { await trim(60); await new Promise((r) => setTimeout(r, 700)); }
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

  async function setSub(k, reload = true) {
    const was = sub; sub = k; cues = []; cap.textContent = '';
    if (k.startsWith('f')) { try { cues = await get('/api/subfile?id=' + k.slice(1)); } catch { sub = ''; } }
    if (reload && (k.startsWith('e') || (was.startsWith('e') && info.direct))) start_(pos());
  }
  function drawMenu() {
    const b = (g, k, on, label) => `<button data-${g}="${esc(k)}" class="${on ? 'on' : ''}">${esc(label)}</button>`;
    const nm = (s, i) => [lang(s.lang) || `Track ${i + 1}`, s.title && !/https?:|www\.|\.\w{2,3}$/i.test(s.title) && s.title.toLowerCase() !== lang(s.lang).toLowerCase() ? s.title : ''].filter(Boolean).join(', ') + (s.channels > 2 ? ' (surround)' : '');
    const number = (l) => l.map((x, i) => { const same = l.filter((y) => y === x).length > 1; return same ? `${x} ${l.slice(0, i + 1).filter((y) => y === x).length}` : x; }), an = number(info.audio.map(nm)), sn = number(info.subs.map(nm));
    const size = pref.get('subsize') || '1', fit = v.style.objectFit || 'contain';
    menu.innerHTML = panel === 'audio' ? '<h3>Audio</h3>' + (info.audio.map((s, i) => b('au', i, i === audio, an[i])).join('') || '<h3>This file has no sound</h3>')
      : panel === 'subs' ? '<h3>Subtitles</h3>' + b('su', '', !sub, 'Off') + info.subs.map((s, i) => b('su', 'e' + i, sub === 'e' + i, sn[i])).join('') + (file.subs || []).map((s) => b('su', 'f' + s.id, sub === 'f' + s.id, s.name)).join('')
        + (!info.subs.length && !file.subs?.length ? '<h3>This file has no text subtitles</h3>' : '<h3>Text size</h3>' + [['0.75', 'Small'], ['1', 'Normal'], ['1.35', 'Large']].map(([k, n]) => b('sz', k, size === k, n)).join('')
        + `<h3>Timing: ${shift ? Math.abs(shift).toFixed(1) + ' s ' + (shift > 0 ? 'later' : 'earlier') : 'as in the file'}</h3>` + b('sh', '-0.5', false, 'Show 0.5 s earlier') + b('sh', '0.5', false, 'Show 0.5 s later'))
      : '<h3>Speed</h3>' + [0.5, 0.75, 1, 1.25, 1.5, 2].map((x) => b('sp', x, v.playbackRate === x, x === 1 ? 'Normal' : x + '×')).join('')
        + '<h3>Picture</h3>' + [['contain', 'Whole picture'], ['cover', 'Fill the screen'], ['fill', 'Stretch']].map(([k, n]) => b('fi', k, fit === k, n)).join('');
  }

  function paint() {
    const p = drag ?? pos(), pct = (x) => (dur ? Math.min(100, (x / dur) * 100) : 0) + '%';
    $('.now').style.width = pct(p); $('.buf').style.width = pct(Math.max(p, ahead(p)));
    $('.time').textContent = `${clock(p)} / ${clock(dur)}`; seekbar.setAttribute('aria-valuetext', clock(p)); seekbar.setAttribute('aria-valuenow', Math.round(p)); seekbar.setAttribute('aria-valuemax', Math.round(dur));
    const t = v.currentTime, on = sub && want == null ? cues.filter((c) => c[0] + shift <= t && c[1] + shift > t).map((c) => c[2].replace(/<[^>]+>|\{[^}]*\}/g, '').replace(/&nbsp;/g, ' ').replace(/&lt;/g, '<').replace(/&gt;/g, '>').replace(/&amp;/g, '&')) : [];
    const text = [...new Set(on)].join('\n'); if (cap.textContent !== text) cap.textContent = text;
  }
  const report = () => { if (want == null && v.currentTime > 5) { saved = Date.now(); onProgress(v.currentTime, dur); } };
  function wake() { root.classList.remove('idle'); clearTimeout(idle); idle = setTimeout(() => { if (!v.paused && menu.hidden && drag == null) root.classList.add('idle'); }, 2800); }
  let levelOff = 0, rolled = 0;
  function volume(step) {
    if (step > 0) v.muted = false;
    v.volume = Math.round(Math.max(0, Math.min(1, v.volume + step)) * 100) / 100;
    const l = $('.level'), p = v.muted ? 0 : Math.round(v.volume * 100);
    l.innerHTML = `${icon(p ? 'vol' : 'mute')}<i><b style="width:${p}%"></b></i><span>${p}%</span>`; l.hidden = false;
    clearTimeout(levelOff); levelOff = setTimeout(() => { l.hidden = true; }, 1200);
  }
  // One notch of the wheel is 5%. A touchpad sends many small moves, so they are added up first.
  root.onwheel = (e) => {
    if (e.ctrlKey || e.target.closest('.menu')) return;
    e.preventDefault(); if (locked) return wake();
    const d = e.deltaMode ? e.deltaY * 40 : e.deltaY; if (d * rolled < 0) rolled = 0; rolled += d;
    const n = Math.min(3, Math.floor(Math.abs(rolled) / 50)); if (!n) return;
    const notch = Math.abs(d) >= 50 ? 1 : n; volume(-Math.sign(rolled) * 0.05 * notch); rolled = 0;
  };
  const toggle = () => (v.paused ? v.play().catch(() => {}) : v.pause());
  const full = () => (document.fullscreenElement ? document.exitFullscreen() : root.requestFullscreen?.().catch(() => {}));
  const act = { play: toggle, b10: () => seek(pos() - 10), f10: () => seek(pos() + 10), mute: () => { v.muted = !v.muted; }, full, close: () => onClose(), next: () => onNext(), retry: () => { tries = 0; info ? start_(pos()) : boot(); }, 
    audio: () => show('audio'), subs: () => show('subs'), more: () => show('more'), pip: () => (document.pictureInPictureElement ? document.exitPictureInPicture() : v.requestPictureInPicture()).catch(() => {}),
    lock: () => { locked = true; menu.hidden = true; root.classList.add('locked'); wake(); }, unlock: () => { locked = false; root.classList.remove('locked'); wake(); } };
  function show(p) { menu.hidden = !info || (!menu.hidden && panel === p); panel = p; if (!menu.hidden) drawMenu(); }
  cap.style.setProperty('--size', pref.get('subsize') || '1');

  v.ontimeupdate = () => { paint(); if (Date.now() - saved > 8000) report(); };
  v.onprogress = paint; v.onwaiting = () => { spin.hidden = false; }; v.onplaying = v.oncanplay = () => { if (want == null) spin.hidden = true; };
  v.onplay = v.onpause = () => { $('[data-a=play]').innerHTML = icon(v.paused ? 'play' : 'pause'); if (v.paused) report(); wake(); };
  v.onvolumechange = () => { $('[data-a=mute]').innerHTML = icon(v.muted || !v.volume ? 'mute' : 'vol'); pref.set('volume', v.volume); $('input').value = v.volume; };
  v.onended = () => { onProgress(dur, dur); if (next) onNext(); else wake(); };
  v.onerror = () => { if (dead || !v.error || !v.src) return; if (!force) { force = true; start_(pos()); } else fail('The file may be damaged, or the media server did not answer.'); };
  $('input').oninput = (e) => { v.volume = +e.target.value; v.muted = false; };
  root.onmousemove = root.ontouchstart = wake;
  root.onclick = (e) => {
    const b = e.target.closest('button');
    if (locked && !['unlock', 'retry', 'close'].includes(b?.dataset.a)) return wake();
    if (b?.dataset.a) return act[b.dataset.a]();
    if (b?.dataset.au) { audio = +b.dataset.au; pref.set('audio', info.audio[audio].lang || ''); start_(pos()); return drawMenu(); }
    if (b && 'su' in b.dataset) { pref.set('sub', b.dataset.su ? (info.subs[+b.dataset.su.slice(1)]?.lang || 'eng') : ''); setSub(b.dataset.su); return drawMenu(); }
    if (b?.dataset.sz) { pref.set('subsize', b.dataset.sz); cap.style.setProperty('--size', b.dataset.sz); return drawMenu(); }
    if (b?.dataset.sh) { shift = Math.round((shift + +b.dataset.sh) * 10) / 10; paint(); return drawMenu(); }
    if (b?.dataset.fi) { v.style.objectFit = b.dataset.fi; return drawMenu(); }
    if (b?.dataset.sp) { v.playbackRate = v.defaultPlaybackRate = +b.dataset.sp; return drawMenu(); }
    if (e.target === v || e.target.classList.contains('ui')) { if (!menu.hidden) menu.hidden = true; else toggle(); }
  };
  root.ondblclick = (e) => { if (!locked && (e.target === v || e.target.classList.contains('ui'))) full(); };
  const at = (e) => { const r = seekbar.getBoundingClientRect(); return Math.max(0, Math.min(1, (e.clientX - r.left) / r.width)) * dur; };
  seekbar.onpointermove = (e) => { const o = $('output'), t = at(e); o.textContent = clock(t); o.style.left = (dur ? (t / dur) * 100 : 0) + '%'; if (drag != null) { drag = t; paint(); } };
  seekbar.onpointerdown = (e) => { seekbar.setPointerCapture(e.pointerId); drag = at(e); paint(); };
  seekbar.onpointerup = () => { if (drag != null) { const t = drag; drag = null; seek(t); } };
  const keys = (e) => {
    if (e.ctrlKey || e.metaKey || e.altKey || e.target.type === 'range') return;
    if (locked) { if (!e.target.closest?.('.unlock')) e.preventDefault(); return wake(); }
    const k = e.key.toLowerCase(), onButton = e.target.closest?.('button');
    const f = { ' ': onButton ? null : toggle, k: toggle, arrowleft: act.b10, arrowright: act.f10, j: act.b10, l: act.f10, f: full, m: act.mute, n: next && onNext, arrowup: () => volume(0.05), arrowdown: () => volume(-0.05), escape: () => { if (!menu.hidden) menu.hidden = true; else if (!document.fullscreenElement) onClose(); } }[k];
    if (f) { e.preventDefault(); f(); wake(); }
  };
  document.addEventListener('keydown', keys);

  async function boot() {
    try {
      info = await get('/api/info?id=' + file.id); if (dead) return; dur = info.duration;
      const al = pref.get('audio'), sl = pref.get('sub');
      audio = Math.max(0, al ? info.audio.findIndex((s) => s.lang === al) : info.audio.findIndex((s) => s.def));
      if (sl) { const i = info.subs.findIndex((s) => s.lang === sl); if (i >= 0) sub = 'e' + i; else if (file.subs?.length) await setSub('f' + file.subs[0].id, false); }
      start_(start || 0);
    } catch (e) { fail(e.message); }
  }
  boot(); wake(); paint();
  const tick = setInterval(paint, 200);
  return () => { report(); dead = true; job++; ctl?.abort(); clearInterval(tick); clearTimeout(poll); clearTimeout(idle); clearTimeout(hop); clearTimeout(levelOff); root.onwheel = null; document.removeEventListener('keydown', keys); v.onerror = null; v.removeAttribute('src'); v.load(); URL.revokeObjectURL(blob); if (document.fullscreenElement) document.exitFullscreen(); root.hidden = true; root.innerHTML = ''; document.body.classList.remove('watching'); };
}
export { esc, get, clock };
