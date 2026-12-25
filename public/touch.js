// Things that answer to the finger or the mouse: the drop of glass in the bottom bar and the big posters.
import { lens } from '/lens.js';
const calm = matchMedia('(prefers-reduced-motion:reduce)');

/** The marker of the bottom bar is a drop of glass. It glides to the open section, can be pulled along with a finger, and bends the icons it passes. */
export function drop(bar, open) {
  const g = document.createElement('i'); g.className = 'glob'; g.setAttribute('aria-hidden', 'true'); bar.append(g); bar.classList.add('hasglob');
  let x = null, v = 0, to = 0, w = 0, frame = 0, held = false, pulled = false, from = 0, start = 0, last = 0, size = 1, block = false;
  const tabs = () => [...bar.querySelectorAll('a:not([hidden])')], put = () => { const s = Math.min(0.22, Math.abs(v) / 90); g.style.transform = `translateX(${x}px) scale(${size * (1 + s)},${size * (1 - s * 0.45)})`; };
  function step() {
    const goal = held && pulled ? to : target(), want = held && pulled ? 1.2 : 1; v = (v + (goal - x) * 0.13) * 0.74; x += v; size += (want - size) * 0.2; put();
    if (!held && Math.abs(v) < 0.05 && Math.abs(goal - x) < 0.3 && Math.abs(size - 1) < 0.004) { x = goal; v = 0; size = 1; put(); g.classList.remove('live'); frame = 0; return; }
    frame = requestAnimationFrame(step);
  }
  const target = () => bar.querySelector('a.on')?.offsetLeft ?? x ?? 0, run = () => { if (!frame) { g.classList.add('live'); frame = requestAnimationFrame(step); } };
  function move() { const on = bar.querySelector('a.on'); g.hidden = !on; if (!on) { x = null; return; } if (w !== on.offsetWidth) { w = on.offsetWidth; g.style.width = w + 'px'; } if (x === null || calm.matches) { x = on.offsetLeft; v = 0; put(); } else if (Math.abs(x - on.offsetLeft) > 0.5) run(); }
  const near = (px) => tabs().reduce((a, b) => (Math.abs(b.offsetLeft + b.offsetWidth / 2 - px) < Math.abs(a.offsetLeft + a.offsetWidth / 2 - px) ? b : a));
  bar.addEventListener('pointerdown', (e) => { if (e.button || g.hidden) return; held = true; pulled = false; start = e.clientX; from = x ?? 0; });
  bar.addEventListener('pointermove', (e) => {
    if (!held) return; if (!pulled) { if (Math.abs(e.clientX - start) < 7) return; pulled = true; bar.setPointerCapture(e.pointerId); from = Math.abs(e.clientX - bar.getBoundingClientRect().left - x - w / 2) > w ? e.clientX - bar.getBoundingClientRect().left - w / 2 : x; start = e.clientX; }
    const l = tabs(), max = l.at(-1).offsetLeft; to = Math.max(l[0].offsetLeft - 6, Math.min(max + 6, from + e.clientX - start)); const n = near(to + w / 2); if (n !== last) { last = n; l.forEach((a) => a.classList.toggle('on', a === n)); } run();
  });
  const end = (e) => { if (!held) return; held = false; if (!pulled) return; block = true; setTimeout(() => { block = false; }, 60); run(); if (e.type === 'pointerup' && last) open(last); last = 0; };
  bar.addEventListener('pointerup', end); bar.addEventListener('pointercancel', end); bar.addEventListener('click', (e) => { if (block) { e.preventDefault(); e.stopPropagation(); } }, true);
  // Only the sections are watched: the drop changes its own class, and answering to that would never end.
  const eye = new MutationObserver(() => { if (!(held && pulled)) move(); }); for (const a of bar.querySelectorAll('a')) eye.observe(a, { attributes: true, attributeFilter: ['class', 'hidden'] }); addEventListener('resize', () => { x = null; w = 0; move(); }); move(); lens(g);
}

/** Posters that lean towards the mouse and can be pulled with it. [go] brings one to the middle, [at] says which one is there. */
export function lively(row, go, at) {
  if (!matchMedia('(hover:hover)').matches) return; const cards = [...row.children]; row.classList.add('mouse');
  for (const c of cards) {
    const f = c.firstElementChild; let frame = 0, px = 0, py = 0;
    if (!calm.matches) c.addEventListener('pointermove', (e) => { if (e.pointerType !== 'mouse') return; const b = c.getBoundingClientRect(); px = (e.clientX - b.left) / b.width - 0.5; py = (e.clientY - b.top) / b.height - 0.5; frame ||= requestAnimationFrame(() => { frame = 0; f.style.setProperty('--rx', (-py * 11).toFixed(2) + 'deg'); f.style.setProperty('--ry', (px * 13).toFixed(2) + 'deg'); f.style.setProperty('--mx', (px + 0.5) * 100 + '%'); f.style.setProperty('--my', (py + 0.5) * 100 + '%'); }); });
    c.addEventListener('pointerleave', () => { cancelAnimationFrame(frame); frame = 0; f.style.setProperty('--rx', '0deg'); f.style.setProperty('--ry', '0deg'); });
  }
  let down = false, pull = false, x0 = 0, s0 = 0, lx = 0, lt = 0, v = 0, off = 0;
  row.addEventListener('dragstart', (e) => e.preventDefault());
  row.addEventListener('pointerdown', (e) => { if (e.pointerType !== 'mouse' || e.button) return; down = true; pull = false; x0 = lx = e.clientX; s0 = row.scrollLeft; lt = e.timeStamp; v = 0; });
  const move = (e) => { if (!down) return; if (!e.buttons) return up();   // let go outside the window
    const d = e.clientX - x0; if (!pull && Math.abs(d) < 6) return; if (!pull) { pull = true; clearTimeout(off); row.classList.add('pull'); } const dt = Math.max(1, e.timeStamp - lt); v = 0.7 * v + (0.3 * (e.clientX - lx)) / dt; lx = e.clientX; lt = e.timeStamp; row.scrollLeft = s0 - d; };
  const up = () => { if (!down) return; down = false; if (!pull) return; const d = lx - x0, i = at(), n = Math.abs(v) > 0.35 ? i + (Math.abs(d) > cards[0].offsetWidth * 0.6 ? 0 : v < 0 ? 1 : -1) : i; go(Math.max(0, Math.min(cards.length - 1, n)), true); off = setTimeout(() => row.classList.remove('pull'), 650); setTimeout(() => { pull = false; }, 30); };
  addEventListener('pointermove', move, { passive: true }); addEventListener('pointerup', up); addEventListener('blur', up);
  row.addEventListener('click', (e) => { if (pull) { e.preventDefault(); e.stopPropagation(); } }, true);
  return () => { removeEventListener('pointermove', move); removeEventListener('pointerup', up); removeEventListener('blur', up); };
}

/** Rows of cards that the mouse can take hold of: they follow the hand and glide on when let go. A pull never opens a film. */
export function pullable(root) {
  if (!matchMedia('(hover:hover)').matches) return; let s = null, x0 = 0, s0 = 0, lx = 0, lt = 0, v = 0, on = false, glide = 0, moved = false;
  root.addEventListener('dragstart', (e) => { if (e.target.closest?.('.strip')) e.preventDefault(); });
  root.addEventListener('pointerdown', (e) => { cancelAnimationFrame(glide); moved = false; const r = e.pointerType === 'mouse' && !e.button && e.target.closest('.strip'); if (!r || r.scrollWidth <= r.clientWidth) return; s = r; on = false; x0 = lx = e.clientX; s0 = r.scrollLeft; lt = e.timeStamp; v = 0; });
  const end = () => {
    if (!s) return; const r = s; s = null; if (!on) return; on = false; r.classList.remove('pull'); setTimeout(() => { moved = false; }, 40); if (Math.abs(v) < 0.05 || calm.matches) return;
    let last = 0, at = r.scrollLeft; const step = (n) => { const d = last ? Math.min(40, n - last) : 16; last = n; at -= v * d; r.scrollLeft = at; v *= 0.996 ** d; if (Math.abs(v) > 0.02 && at > 0 && at < r.scrollWidth - r.clientWidth) glide = requestAnimationFrame(step); }; glide = requestAnimationFrame(step);
  };
  addEventListener('pointermove', (e) => { if (!s) return; if (!e.buttons) return end(); const d = e.clientX - x0; if (!on) { if (Math.abs(d) < 6) return; on = moved = true; s.classList.add('pull'); } const dt = Math.max(1, e.timeStamp - lt); v = 0.65 * v + (0.35 * (e.clientX - lx)) / dt; if (e.timeStamp - lt > 90) v = 0; lx = e.clientX; lt = e.timeStamp; s.scrollLeft = s0 - d; }, { passive: true });
  addEventListener('pointerup', (e) => { if (e.timeStamp - lt > 90) v = 0; end(); }); addEventListener('blur', end);
  root.addEventListener('click', (e) => { if (moved && e.target.closest('.strip')) { e.preventDefault(); e.stopPropagation(); moved = false; } }, true);
}
