// Which genres each title has: made by tools/genres.mjs. The bits are in the order of Genres.kt in the Android app.
import fs from 'node:fs';
const NAMES = [[28, 'Action'], [12, 'Adventure'], [16, 'Animation'], [35, 'Comedy'], [80, 'Crime'], [99, 'Documentary'], [18, 'Drama'], [10751, 'Family'], [14, 'Fantasy'], [36, 'History'], [27, 'Horror'], [10402, 'Music'], [9648, 'Mystery'], [10749, 'Romance'], [878, 'Science Fiction'], [53, 'Thriller'], [10752, 'War'], [37, 'Western'], [10764, 'Reality'], [10767, 'Talk and News']];
const SHOWN = [28, 35, 18, 10749, 53, 27, 878, 14, 12, 80, 9648, 16, 10751, 99, 36, 10752, 10402, 37, 10764, 10767];
export const bit = (id) => { const i = NAMES.findIndex((x) => x[0] === +id); return i < 0 ? 0 : 1 << i; };
const TV = { 10759: [28, 12], 10762: [10751], 10763: [10767], 10765: [878, 14], 10766: [18], 10768: [10752] }, WORDS = { 'sci-fi': 878, 'sci-fi & fantasy': 10765, 'action & adventure': 10759, kids: 10762, children: 10751, 'war & politics': 10768, soap: 10766, news: 10763, talk: 10767, 'talk show': 10767, musical: 10402, biography: 36, anime: 16, 'reality-tv': 10764, suspense: 53 };
/** Names of genres, as another server writes them, in bits. */
export const maskOf = (names) => names.map((n) => WORDS[n.trim().toLowerCase()] || NAMES.find((x) => x[1].toLowerCase() === n.trim().toLowerCase())?.[0]).filter(Boolean).flatMap((i) => TV[i] || [i]).reduce((m, i) => m | bit(i), 0);
export class Genres {
  constructor(files) { this.m = new Map(); for (const f of files) try { for (const l of fs.readFileSync(f, 'utf8').split('\n')) { const t = l.indexOf('\t'); if (t > 0) this.m.set(l.slice(0, t), parseInt(l.slice(t + 1), 36)); } break; } catch {} }
  of(i) { return (i.genre || 0) | (this.m.get(i.twin + (i.show ? 's' : '')) || 0) | (i.cat === 'documentary' ? bit(99) : i.cat.startsWith('animation') ? bit(16) : 0); }
  page(lib) {
    if (Object.hasOwn(lib, '_genres') && lib._genres?.[0] === lib.version) return lib._genres[1];
    const all = [...lib.items.values()], best = lib.trending().filter((i) => !i.cam), used = new Set(), newest = (l) => l.sort((a, b) => b.added - a.added);
    const art = (l) => { const i = l.find((x) => x.poster && !used.has(x.twin)) || l.find((x) => x.poster); if (i) used.add(i.twin); return i?.id; };
    const genres = SHOWN.map((id) => { const b = bit(id), l = all.filter((i) => i.cat !== 'tutorial' && this.of(i) & b); return { id, name: NAMES.find((x) => x[0] === id)[1], count: new Set(l.map((i) => i.twin)).size, art: art([...best.filter((i) => this.of(i) & b), ...newest(l)]) }; }).filter((g) => g.count > 2);
    const more = lib.categories().filter((c) => ['shows', 'tutorial', 'wrestling'].includes(c.key)).map((c) => ({ cat: c.key, name: c.label, count: c.count, art: art(newest([...lib.cats.get(c.key).items])) }));
    lib._genres = [lib.version, { genres, more }]; return lib._genres[1];
  }
}
