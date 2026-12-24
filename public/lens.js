// Clear glass: what lies behind stays sharp and only bends along the rim, like a thick pane does.
// The bending is a picture in which red and green say how far each point is moved; the browser's own filter does the rest.
const real = !!window.chrome || /Chrome\//.test(navigator.userAgent), made = new Map();
let n = 0, svg = null;
function map(w, h, r) {
  const c = document.createElement('canvas'); c.width = w; c.height = h; const g = c.getContext('2d'), d = g.createImageData(w, h), rim = Math.min(h * 0.42, 30);
  for (let y = 0; y < h; y++) for (let x = 0; x < w; x++) {
    // Distance to the rounded edge, and the direction away from it.
    const px = x + 0.5 - w / 2, py = y + 0.5 - h / 2, qx = Math.abs(px) - (w / 2 - r), qy = Math.abs(py) - (h / 2 - r);
    let nx = 0, ny = 0, off; if (qx > 0 && qy > 0) { const l = Math.hypot(qx, qy) || 1; off = r - l; nx = qx / l; ny = qy / l; } else if (qx > qy) { off = r - qx; nx = 1; } else { off = r - qy; ny = 1; }
    const k = off < 0 ? 0 : Math.max(0, 1 - off / rim), m = k * k * k, i = (y * w + x) * 4;
    d.data[i] = 128 - Math.sign(px) * nx * m * 127; d.data[i + 1] = 128 - Math.sign(py) * ny * m * 127; d.data[i + 2] = 128; d.data[i + 3] = 255;
  }
  g.putImageData(d, 0, 0); return c.toDataURL();
}
function make(el) {
  const w = Math.round(el.offsetWidth), h = Math.round(el.offsetHeight); if (!w || !h) return; const o = made.get(el); if (o.w === w && o.h === h) return; o.w = w; o.h = h;
  const r = Math.min(h / 2, parseFloat(getComputedStyle(el).borderRadius) || 0), id = `lens${o.id}-${w}x${h}`;
  if (!svg) { svg = document.createElementNS('http://www.w3.org/2000/svg', 'svg'); svg.setAttribute('width', 0); svg.setAttribute('height', 0); svg.style.cssText = 'position:absolute;pointer-events:none'; document.body.append(svg); }
  o.f?.remove(); const t = document.createElement('template');
  t.innerHTML = `<svg xmlns="http://www.w3.org/2000/svg"><filter id="${id}" x="0" y="0" width="${w}" height="${h}" filterUnits="userSpaceOnUse" primitiveUnits="userSpaceOnUse" color-interpolation-filters="sRGB"><feImage href="${map(w, h, r)}" x="0" y="0" width="${w}" height="${h}" preserveAspectRatio="none" result="m"/><feGaussianBlur in="SourceGraphic" stdDeviation="1" result="s"/><feDisplacementMap in="s" in2="m" scale="${Math.round(Math.min(h * 1.1, 74))}" xChannelSelector="R" yChannelSelector="G"/></filter></svg>`;
  o.f = t.content.querySelector('filter'); svg.append(o.f); el.style.setProperty('--lens', `url(#${id}) saturate(1.35) brightness(1.06)`);
}
const watch = window.ResizeObserver ? new ResizeObserver((l) => l.forEach((e) => make(e.target))) : null;
/** Gives an element that stays in place a pane of its own. */
export function lens(el) { if (!el || !real || !watch || made.has(el)) return; made.set(el, { id: ++n }); watch.observe(el); }
