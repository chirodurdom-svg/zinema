// Asks TMDB for the genres of every title and writes android/app/src/main/assets/genres.tsv for the app.
// node tools/genres.mjs [seconds]   Can be stopped and started again: what is known is kept.
import fs from 'node:fs'; import path from 'node:path'; import { fileURLToPath } from 'node:url';
const root = (process.env.ROOT || path.join(path.dirname(fileURLToPath(import.meta.url)), '..')), assets = path.join(root, 'android/app/src/main/assets'), out = process.env.OUT || path.join(assets, 'genres.tsv');
const key = fs.readFileSync(path.join(root, 'android/tmdb.txt'), 'utf8').split(/\s+/).find((x) => /^[a-f0-9]{32}$/.test(x)), until = Date.now() + 1000 * (+process.argv[2] || 3600);
// Exactly like norm() in Parse.kt.
const norm = (s) => s.normalize('NFKD').replace(/[\u0300-\u036f'’`.]/g, '').toLowerCase().replace(/&/g, ' and ').replace(/[^\p{L}\p{Nd}]+/gu, ' ').trim();
// The bit of each genre; the same order as in Genres.kt.
const ORDER = [28, 12, 16, 35, 80, 99, 18, 10751, 14, 36, 27, 10402, 9648, 10749, 878, 53, 10752, 37, 10764, 10767], TV = { 10759: [28, 12], 10762: [10751], 10763: [10767], 10765: [878, 14], 10766: [18], 10768: [10752] };
const mask = (ids) => ids.flatMap((i) => TV[i] || [i]).reduce((m, i) => (ORDER.includes(i) ? m | (1 << ORDER.indexOf(i)) : m), 0);
const known = new Map(); if (fs.existsSync(out)) for (const l of fs.readFileSync(out, 'utf8').split('\n')) { const [k, m] = l.split('\t'); if (k) known.set(k, parseInt(m, 36)); }
const want = new Map();
for (const f of fs.readdirSync(path.join(assets, 'library'))) { const [h, ...l] = fs.readFileSync(path.join(assets, 'library', f), 'utf8').trimEnd().split('\n').map((x) => x.split('\t')); if (['tutorial', 'wrestling'].includes(h[2])) continue;
  for (const x of l) { const t = { title: x[1], year: +x[2], show: x[5] === '1' }, k = norm(t.title).replace(/ /g, '') + '|' + t.year + (t.show ? 's' : ''); if (!known.has(k)) want.set(k, t); } }
console.log('known', known.size, 'to ask', want.size);
let gate = Date.now(); const slot = async () => { const at = (gate = Math.max(gate + 28, Date.now())); const w = at - Date.now(); if (w > 0) await new Promise((r) => setTimeout(r, w)); };
async function ask(kind, name, extra) { for (let n = 0; n < 4; n++) { await slot(); try { const r = await fetch(`https://api.themoviedb.org/3/search/${kind}?include_adult=false&query=${encodeURIComponent(name)}${extra}&api_key=${key}`, { signal: AbortSignal.timeout(12000) }); if (r.status === 429) { gate += 2000; continue; } if (r.ok) return (await r.json()).results || []; if (r.status === 401) throw new Error('key'); } catch (e) { if (e.message === 'key') throw e; } await new Promise((r) => setTimeout(r, 500 * (n + 1))); } return null; }
function score(t, o) { const w = norm(t.title).replace(/ /g, ''), names = [o.title, o.name, o.original_title, o.original_name].filter(Boolean).map((x) => norm(x).replace(/ /g, '')).filter(Boolean), y = +(o.release_date || o.first_air_date || '').slice(0, 4) || 0, near = t.year && y && Math.abs(t.year - y) <= 1;
  return (names.includes(w) ? 3 : w.length > 5 && names.some((n) => n.startsWith(w) || (n.length > 5 && w.startsWith(n))) ? 1 : -5) + (near ? 2 : t.year && y ? -2 : 0); }
async function find(t) { const name = t.title.replace(/(?<=\w)-(?=\w)/g, ' '); let broke = false;
  for (const kind of t.show ? ['tv', 'movie'] : ['movie', 'tv']) for (const extra of t.year ? [(kind === 'tv' ? '&first_air_date_year=' : '&year=') + t.year, ''] : ['']) { const l = await ask(kind, name, extra); if (!l) { broke = true; continue; } const b = l.slice(0, 10).map((o) => [score(t, o), o]).sort((a, c) => c[0] - a[0])[0]; if (b && b[0] >= 2) return mask(b[1].genre_ids || []); }
  return broke ? null : 0; }
const save = () => { fs.writeFileSync(out + '.tmp', [...known].sort((a, b) => (a[0] < b[0] ? -1 : 1)).map(([k, m]) => k + '\t' + m.toString(36)).join('\n') + '\n'); fs.renameSync(out + '.tmp', out); };
const q = [...want]; let n = 0, last = Date.now();
await Promise.all(Array.from({ length: 24 }, async () => { while (q.length && Date.now() < until) { const [k, t] = q.pop(), m = await find(t); if (m !== null) known.set(k, m); if (++n % 1000 === 0) { save(); console.log(n, 'done,', q.length, 'left,', Math.round((Date.now() - last) / 1000), 's'); last = Date.now(); } } }));
save(); const v = [...known.values()]; console.log('finished', known.size, 'with a genre', v.filter(Boolean).length, 'left', q.length);
