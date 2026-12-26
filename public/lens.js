// Clear glass: what lies behind stays sharp and only bends along the rim, like a thick pane does.
// The bending is a picture in which red and green say how far each point is moved; the browser's own filter does the rest.
// Panes of the same size share one filter.
const real = !!window.chrome || /Chrome\//.test(navigator.userAgent), filters = new Map(), size = new WeakMap();
let svg = null;
function map(w, h, r) {
  const c = document.createElement('canvas'), kx = Math.min(1, 420 / w), ky = Math.min(1, 420 / h), cw = c.width = Math.ceil(w * kx), ch = c.height = Math.ceil(h * ky), g = c.getContext('2d'), d = g.createImageData(cw, ch), rim = Math.min(h * 0.42, 30);
  for (let y = 0; y < ch; y++) for (let x = 0; x < cw; x++) {
    // Distance to the rounded edge, and the direction away from it.
    const px = (x + 0.5) / kx - w / 2, py = (y + 0.5) / ky - h / 2, qx = Math.abs(px) - (w / 2 - r), qy = Math.abs(py) - (h / 2 - r);
    let nx = 0, ny = 0, off; if (qx > 0 && qy > 0) { const l = Math.hypot(qx, qy) || 1; off = r - l; nx = qx / l; ny = qy / l; } else if (qx > qy) { off = r - qx; nx = 1; } else { off = r - qy; ny = 1; }
    const k = off < 0 ? 0 : Math.max(0, 1 - off / rim), m = k * k * k, i = (y * cw + x) * 4;
    d.data[i] = 128 - Math.sign(px) * nx * m * 127; d.data[i + 1] = 128 - Math.sign(py) * ny * m * 127; d.data[i + 2] = 128; d.data[i + 3] = 255;
  }
  g.putImageData(d, 0, 0); return c.toDataURL();
}
function filter(w, h, r) {
  const id = `lens-${w}x${h}-${r}`; if (filters.has(id)) return id;
  if (!svg) { svg = document.createElementNS('http://www.w3.org/2000/svg', 'svg'); svg.setAttribute('width', 0); svg.setAttribute('height', 0); svg.style.cssText = 'position:absolute;pointer-events:none'; document.documentElement.append(svg); }
  const t = document.createElement('template');
  t.innerHTML = `<svg xmlns="http://www.w3.org/2000/svg"><filter id="${id}" x="0" y="0" width="${w}" height="${h}" filterUnits="userSpaceOnUse" primitiveUnits="userSpaceOnUse" color-interpolation-filters="sRGB"><feImage href="${map(w, h, r)}" x="0" y="0" width="${w}" height="${h}" preserveAspectRatio="none" result="m"/><feGaussianBlur in="SourceGraphic" stdDeviation="0.6" result="s"/><feDisplacementMap in="s" in2="m" scale="${Math.round(Math.min(h * 1.1, 74))}" xChannelSelector="R" yChannelSelector="G"/></filter></svg>`;
  const f = t.content.querySelector('filter'); svg.append(f); filters.set(id, f);
  // Windows are resized and pages come and go: sizes nobody uses any more are let go.
  if (filters.size > 120) { const used = new Set([...document.querySelectorAll('[data-lens]')].map((e) => e.dataset.lens)); for (const [k, x] of filters) if (!used.has(k) && k !== id) { x.remove(); filters.delete(k); } }
  return id;
}
const clear = () => !document.body.matches('.frost,.lite');
function make(el) {
  if (!clear()) return;
  const w = Math.round(el.offsetWidth), h = Math.round(el.offsetHeight); if (!w || !h) return; const key = w + 'x' + h; if (size.get(el) === key) return; size.set(el, key);
  const id = filter(w, h, Math.round(Math.min(h / 2, parseFloat(getComputedStyle(el).borderTopLeftRadius) || 0))); el.dataset.lens = id; el.style.setProperty('--lens', `url(#${id}) saturate(1.35) brightness(1.06)`);
}
const watch = window.ResizeObserver ? new ResizeObserver((l) => l.forEach((e) => make(e.target))) : null;
/** Gives an element that stays in place a pane of its own. */
addEventListener('glass', () => { if (clear()) document.querySelectorAll('.pane,#dock,#search,#nav,.glob').forEach((e) => { if (size.has(e)) make(e); }); });
export function lens(el) { if (!el || !real || !watch || size.has(el)) return; size.set(el, ''); watch.observe(el); }

/** Everything that floats is a pane: buttons, boxes, menus. Only what is on the screen costs anything. */
const PANES = '.x,.act,.epi,.btn,.fnav,.chips button,.tabs,.sets>div,.film .facts>*,.about .facts>span,.about .facts>a,.round,.setfind,.page select,.row>header a,.picks,.sheet>div,.sheet>form,#toast,#recent,.ctl,.menu,.level,.unlock,.ptop .ib,.vbar,.tip,.card.last .pic,.mine,.drop,#back,.dl .bin', PC = ',.tag';   // the labels on the posters are too many for a phone
export function everywhere(wide) {
  if (!real || !watch || !window.IntersectionObserver) return; const seen = new WeakSet(), all = PANES + (wide ? PC : ''); let due = 0;
  const on = (e) => { lens(e); make(e); e.classList.add('pane'); };
  const near = new IntersectionObserver((l) => { for (const { target: e, isIntersecting: is } of l) { if (is) on(e); else e.classList.remove('pane'); } }, { rootMargin: '60px' });
  // Panes inside panes stay plain: the outer one bends the light already. What is on the screen gets its glass before it is first drawn.
  const scan = () => {
    due = 0; const l = []; for (const e of document.querySelectorAll(all)) if (!seen.has(e)) { seen.add(e); if (!e.closest('#player') && !e.parentElement?.closest('.sheet>*,.menu,.ctl,#dock,#recent,.sets>div,.fin')) l.push([e, e.getBoundingClientRect()]); }
    for (const [e, r] of l) { if (r.width && r.bottom > -60 && r.top < innerHeight + 60) on(e); near.observe(e); }
  };
  new MutationObserver(() => { due ||= requestAnimationFrame(scan); }).observe(document.body, { childList: true, subtree: true }); scan();
}
