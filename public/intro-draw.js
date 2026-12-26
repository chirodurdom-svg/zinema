// The picture of the opening, drawn from a worker so that the page being made behind it cannot make it stutter.
export const LEAVE = 3150, LENGTH = 3500;
const REST = 'inema', clamp = (v) => Math.max(0, Math.min(1, v)), ease = (v) => 1 - (1 - clamp(v)) ** 3, both = (x) => { const v = clamp(x); return v < 0.5 ? 4 * v * v * v : 1 - (-2 * v + 2) ** 3 / 2; }, mix = (a, b, t) => a + (b - a) * t;
export function frame(c, g, { W, H, k, ground }, ms) {
    if (c.width !== Math.round(W * k) || c.height !== Math.round(H * k)) { c.width = Math.round(W * k); c.height = Math.round(H * k); }
    g.setTransform(k, 0, 0, k, 0, 0); g.globalAlpha = 1; g.clearRect(0, 0, W, H); const out = 1 - clamp((ms - LEAVE) / 350); g.globalAlpha = out; g.fillStyle = ground; g.fillRect(0, 0, W, H);
    const s = Math.min(W, H, 620), size = s * 0.19; g.font = `700 ${size}px system-ui,sans-serif`; g.textBaseline = 'alphabetic';
    const cap = size * 0.711, gap = size * 0.07, word = cap * 0.8 + gap + g.measureText(REST).width, turn = both((ms - 650) / 650), go = both((ms - 1400) / 550);
    const h = mix(s * 0.36, cap, go), a = mix(0.8, 1, turn) * h, b = mix(1, 0.8, turn) * h, t = mix(0.23, 0.2, go) * h, cx = mix(W / 2, (W - word) / 2 + cap * 0.4, go), cy = H / 2;
    g.save(); g.translate(cx, cy); g.rotate((turn * Math.PI) / 2); const one = ease(ms / 350), two = ease((ms - 180) / 350), three = ease((ms - 360) / 300);
    g.fillStyle = '#f2303c'; g.fillRect(-a / 2, b / 2 - b * one, t, b * one); g.fillRect(a / 2 - t, b / 2 - b * three, t, b * three);
    g.fillStyle = '#b8121e'; const d = t * 1.15, ex = -a / 2 + (a - d) * two, ey = -b / 2 + b * two; g.beginPath(); g.moveTo(-a / 2, -b / 2); g.lineTo(-a / 2 + d, -b / 2); g.lineTo(ex + d, ey); g.lineTo(ex, ey); g.fill(); g.restore();
    let x = (W - word) / 2 + cap * 0.8 + gap; g.fillStyle = '#fff';
    for (let i = 0; i < REST.length; i++) { const p = ease((ms - 1880 - i * 80) / 320); g.globalAlpha = p * out; g.fillText(REST[i], x - (1 - p) * size * 0.12, cy + cap / 2); x += g.measureText(REST[i]).width; }
  }
/** One step for each picture on the screen; after a hiccup it goes on where it was instead of jumping. */
export function run(c, view, first, end) {
  const g = c.getContext('2d'); let ms = 0, last = 0, stopped = false;
  const step = (now) => { if (stopped) return; if (last) ms += Math.min(now - last, 34); last = now; if (ms >= LENGTH) return end(); frame(c, g, view(), ms); first?.(); first = null; requestAnimationFrame(step); };
  requestAnimationFrame(step); return () => { stopped = true; };
}
if (typeof WorkerGlobalScope !== 'undefined' && self instanceof WorkerGlobalScope) {
  let view = null;
  onmessage = ({ data }) => { const fresh = !view; view = data.view; if (fresh) run(data.canvas, () => view, () => postMessage('drawn'), () => postMessage('end')); };
}
