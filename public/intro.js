// The opening of the website and the Windows app: the same drawing as Intro.kt in the Android app.
import { run } from '/intro-draw.js';
export function intro(ground, sound, done) {
  const c = document.createElement('canvas'); c.id = 'intro'; c.setAttribute('aria-hidden', 'true'); document.body.append(c);
  let over = false, tune = null, blocked = false, worker = null, stop = null;
  if (sound) { tune = new Audio('/intro.m4a'); tune.volume = 0.6; tune.preload = 'auto';
    // Browsers keep a page silent until it was clicked or a key was pressed. Then the tune comes with that first click, unless it is a film that starts.
    tune.play().catch((e) => { if (e.name !== 'NotAllowedError') return; blocked = true; const till = Date.now() + 30000, kinds = ['pointerup', 'keydown', 'touchend'], go = () => { for (const k of kinds) removeEventListener(k, go, true); if (Date.now() < till && !document.querySelector('#player:not([hidden])')) { tune.currentTime = 0; tune.play().catch(() => {}); addEventListener('openfilm', () => tune.pause(), { once: true }); } setTimeout(() => { blocked = false; }, 0); }; for (const k of kinds) addEventListener(k, go, true); });
  }
  const leave = (e) => { if (over || (blocked && e?.type)) return; over = true; if (e?.type) tune?.pause(); worker?.terminate(); stop?.(); removeEventListener('resize', fit); c.remove(); done?.(); };
  const view = () => ({ W: innerWidth, H: innerHeight, k: Math.min(2, devicePixelRatio || 1), ground }), fit = () => worker?.postMessage({ view: view() });
  const here = () => { stop = run(c, view, null, leave); };
  // The ground at once, until the first picture is there; then only the drawing, which fades by itself at the end.
  c.style.background = ground;
  if (c.transferControlToOffscreen && window.Worker) {
    worker = new Worker('/intro-draw.js', { type: 'module' });
    worker.onmessage = ({ data }) => (data === 'drawn' ? (c.style.background = 'none') : leave());
    worker.onerror = () => leave();
    const canvas = c.transferControlToOffscreen(); worker.postMessage({ canvas, view: view() }, [canvas]); addEventListener('resize', fit);
  } else { c.style.background = 'none'; here(); }
  setTimeout(leave, 9000); c.onclick = leave; addEventListener('keydown', leave, { once: true });
}
