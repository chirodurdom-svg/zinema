// Turns the raw file list of one category into titles (movies / shows).
import { createHash } from 'node:crypto';

export const VIDEO = /\.(mkv|mp4|avi|m4v|webm|flv|wmv|mpe?g|vob|divx|rmvb|mov|ts|3gp|dat)$/i;
export const IMAGE = /\.(jpe?g|png|jfif|webp|gif)$/i;
const SUB = /\.(srt|vtt|ass)$/i;
const PART_DIR = /^(season|series|specials?|extras?|ova|disc|disk|dvd|cd|part|vol(ume)?|s)[\s._-]*\d*\b/i;
const CAM = /\b(hd-?tc|hd-?cam|hd-?ts|cam-?rip|s-?cam|p-?dvd|pre-?dvd|dvd-?scr|telesync)\b/i;
const collator = new Intl.Collator('en', { numeric: true, sensitivity: 'base' });
export const hash = (s) => createHash('sha1').update(s).digest('base64url').slice(0, 11);

// Known folders. A folder that is not in this list still shows up by itself, as a movie section.
const KNOWN = [
  [/^English Movies \(1080p\)$/i, 'english-1080p', 'English 1080p', 'Movies'],
  [/^English Movies$/i, 'english', 'English', 'Movies'],
  [/^Hindi Movies$/i, 'hindi', 'Hindi', 'Movies'],
  [/^Hindi Dubbed$/i, 'south-hindi', 'South Hindi Dubbed', 'Movies'],
  [/^South Movies$/i, 'south', 'South Indian', 'Movies'],
  [/^Kolkata Bangla/i, 'bangla', 'Kolkata Bangla', 'Movies'],
  [/^Foreign Language/i, 'foreign', 'Foreign Language', 'Movies'],
  [/^Animation Movies$/i, 'animation', 'Animation', 'Movies'],
  [/^Animation Movies \(1080p\)$/i, 'animation-1080p', 'Animation 1080p', 'Movies'],
  [/^IMDb/i, 'imdb', 'IMDb Top 250', 'Movies'],
  [/^3D Movies/i, '3d', '3D Movies', 'Movies'],
  [/^TV-WEB/i, 'tv', 'TV & Web Series', 'Series', 2],
  [/^KOREAN/i, 'korean', 'Korean Series', 'Series', 1],
  [/^Anime/i, 'anime', 'Anime & Cartoon', 'Series', 2],
  [/^Documentary/i, 'documentary', 'Documentary', 'More', 1],
  [/^WWE/i, 'wrestling', 'Wrestling', 'More', 2],
  [/^Awards/i, 'shows', 'Awards & TV Shows', 'More', 2],
  [/^Tutorial/i, 'tutorial', 'Tutorials', 'More', 1],
];
export const ORDER = KNOWN.map((k) => k[1]);
// Folders that only hold other sections.
export const SPLIT = /^SOUTH INDIAN MOVIES$/i;

export function category(folder) {
  const k = KNOWN.find((x) => x[0].test(folder));
  if (k) return { key: k[1], label: k[2], group: k[3], depth: k[4] || 0 };
  return { key: folder.toLowerCase().replace(/[^a-z0-9]+/g, '-').replace(/^-|-$/g, '') || hash(folder), label: folder, group: 'Movies', depth: 0 };
}

const safeDecode = (s) => { try { return decodeURIComponent(s); } catch { return s; } };

export function parseName(raw) {
  let n = raw.trim();
  let rank;
  const r = n.match(/^(\d{1,3})\.\s+(?=\S)|^(\d{2})\s-\s+/);
  if (r) { rank = +(r[1] || r[2]); n = n.slice(r[0].length); }
  let title = n, year = null, end = null;
  const m = n.match(/[([]\s*[^()[\]]*?((?:19|20)\d\d)\b\s*(?:[–-]\s*((?:19|20)\d\d)?)?[^()[\]]*[)\]]/);
  if (m) {
    year = +m[1]; end = m[2] ? +m[2] : null;
    title = m.index > 0 ? n.slice(0, m.index) : n.slice(m[0].length);
  } else if ((year = +(n.match(/[([\s-]((?:19|20)\d\d)[)\]]?\s*(?:\d+p.*)?$/)?.[1] || 0) || null)) {
    title = n.slice(0, n.lastIndexOf(String(year)));
  } else {
    const y = n.match(/[\s._]((?:19|20)\d\d)(?=[\s._]|$)/);
    if (y) { year = +y[1]; title = n.slice(0, y.index); }
  }
  title = title.replace(/[[(][^\])]*[\])]/g, ' ').replace(/\b(2160|1080|720|576|480)p\b.*$/i, ' ')
    .replace(/^#\s*/, '').replace(/\s+/g, ' ').replace(/[\s\-–.([]+$/, '').trim() || n;
  return { title, year, end, rank };
}

export const resOf = (s) => { const m = s.match(/\b(2160|1080|720|576|480)p/i); return m ? +m[1] : /\b4k\b/i.test(s) ? 2160 : 0; };

const cleanBucket = (s) => s.replace(/^(Anime-)?TV Series\s*/i, '').replace(/[★♥♦♣♠#]/g, '').replace(/^\((.+?)\)/, '$1').replace(/\s*1080p\b/i, '').replace(/\s+/g, ' ').trim() || s;

function epLabel(file) {
  const base = file.replace(/\.[^.]+$/, '');
  const m = base.match(/\bS(\d{1,2})[\s._-]*E(\d{1,4})(?:[\s._-]*E(\d{1,4})\b)?/i) || base.match(/\b(\d{1,2})x(\d{2,3})\b/);
  const pretty = base.replace(/^\[[^\]]*\]\s*/, '').replace(/[._]+/g, ' ')
    .replace(/\s*[[(]?\b(2160|1080|720|576|480)p\b.*$/i, '').replace(/\b(WEB-?(HD|DL|Rip)|BluRay|BRRip|HDTV|DVDRip|x26[45]|HEVC)\b.*$/i, '')
    .replace(/\s+/g, ' ').replace(/[\s\-[(]+$/, '').trim() || base;
  return { label: pretty, ep: m ? +m[2] : null };
}

const NUMBERS = [/\b(?:ep|episode|e)[\s._-]*0*(\d{1,4})\b/i, /\s-\s*0*(\d{1,4})(?:v\d)?(?=\s|$|\[|\()/, /^0*(\d{1,3})(?=\s|$)/, /\s0*(\d{1,3})$/];
const COUNTED = new Set(['tv', 'korean', 'anime']);   // sections where a bare number in a file name is an episode
/** "Season 1 Episode 2" instead of the name of the series again and again. The same rules are in Parse.kt. */
function episodes(cat, title, l) {
  const ns = l.map((f) => {
    const base = f.name.replace(/\.[^.]+$/, ''), m = base.match(/\bS(\d{1,2})[\s._-]*E(\d{1,4})(?:[\s._-]*E(\d{1,4})\b)?/i) || base.match(/\b(\d{1,2})x(\d{2,3})\b/), s = f.group.match(/\b(?:season|series)\s*0*(\d{1,2})\b/i)?.[1] ?? m?.[1], season = s === undefined ? null : +s;
    if (isExtra(f.group)) return { season: null, ep: null };
    if (m) return { season, ep: +m[2] + (m[3] ? '-' + +m[3] : ''), sure: true };
    const n = COUNTED.has(cat.key) && NUMBERS.map((r) => f.label.match(r)).find(Boolean); return { season, ep: n ? String(+n[1]) : null };
  });
  const same = {}; l.forEach((f, i) => { if (!ns[i].sure && ns[i].ep != null) { const k = `${f.group}|${ns[i].ep}|${f.res}`; same[k] = (same[k] || 0) + 1; } });
  const again = new RegExp('^' + title.split(/[^\p{L}\p{N}]+/u).filter(Boolean).join('[^\\p{L}\\p{N}]+') + '[^\\p{L}\\p{N}]*', 'iu');
  l.forEach((f, i) => { const n = ns[i]; f.label = n.ep != null && (n.sure || same[`${f.group}|${n.ep}|${f.res}`] === 1) ? (n.season != null ? `Season ${n.season} ` : '') + `Episode ${n.ep}` : f.label.replace(again, '') || f.label; if (n.ep != null) f.ep = parseInt(n.ep, 10); });
}

export function buildCategory(cat, host, rootHref, files) {
  const groups = new Map();
  const images = new Map();
  const subs = new Map();
  for (const f of files) {
    if (!f.href.startsWith(rootHref)) continue;
    const parts = f.href.slice(rootHref.length).split('/').map(safeDecode);
    const name = parts.pop();
    if (IMAGE.test(name)) {
      const k = parts.join('/');
      if (!images.has(k)) images.set(k, []);
      images.get(k).push({ name, href: f.href });
      continue;
    }
    if (SUB.test(name)) {
      const k = parts.join('/');
      if (!subs.has(k)) subs.set(k, []);
      subs.get(k).push({ name, id: hash(host + f.href), href: f.href });
      continue;
    }
    if (!VIDEO.test(name)) continue;
    if (/\b(sample|trailer)\b/i.test(name) && f.size < 120e6) continue;
    let depth;
    if (cat.depth) depth = Math.min(cat.depth, parts.length);
    else { depth = parts.length; while (depth > 1 && PART_DIR.test(parts[depth - 1])) depth--; }
    // A video lying directly in a year/letter folder is a title of its own.
    const loose = depth === 0 || (depth === 1 && !cat.depth && /^\(?(19|20)\d\d\)?/.test(parts[0]) && !parseNameHasText(parts[0])) || (depth === 1 && !cat.depth && /\b(language|movies?)$/i.test(parts[0]))
      || (cat.depth === 2 && parts.length === 1 && /^(anime-)?tv series\b/i.test(parts[0]));
    const dir = parts.slice(0, depth);
    const key = loose ? [...parts, name].join('/') : dir.join('/');
    let g = groups.get(key);
    if (!g) groups.set(key, g = { key, dir: loose ? parts : dir, loose, name: loose ? name.replace(/\.[^.]+$/, '').replace(/[._]+/g, ' ') : dir[depth - 1], files: [] });
    g.files.push({ name, href: f.href, size: f.size, time: f.time, dir: parts.join('/'), rel: loose ? '' : parts.slice(depth).join(' / ') });
  }

  const items = [];
  for (const g of groups.values()) {
    const p = parseName(g.name);
    g.files.sort((a, b) => isExtra(a.rel) - isExtra(b.rel) || collator.compare(a.rel, b.rel) || collator.compare(a.name, b.name));
    const dirKey = g.dir.join('/');
    let pics = g.loose ? [] : images.get(dirKey) || [];
    if (!pics.length && !g.loose) pics = images.get(g.files[0].dir) || [];
    if (!pics.length && !g.loose && g.dir.length > 1 && /collection|trilogy/i.test(g.dir[g.dir.length - 2])) pics = images.get(g.dir.slice(0, -1).join('/')) || [];
    const pic = pics.find((x) => /^a.*L_?\./i.test(x.name)) || pics.find((x) => /^a/i.test(x.name)) || pics[0];
    if (cat.key === 'wrestling' && !/wwe|aew/i.test(p.title)) p.title = `${/aew/i.test(g.dir[0]) ? 'AEW' : 'WWE'} ${p.title}`;
    let res = resOf(g.name), added = 0, cam = CAM.test(g.name);
    const out = g.files.map((f) => {
      const q = resOf(f.name);
      if (q > res) res = q;
      if (f.time > added) added = f.time;
      if (!cam && g.files.length < 4 && CAM.test(f.name)) cam = true;
      const e = epLabel(f.name);
      const s = (subs.get(f.dir) || []).filter((x) => g.files.length === 1 || x.name.startsWith(f.name.replace(/\.[^.]+$/, ''))).map(({ id, name, href }) => ({ id, name, href }));
      return { id: hash(host + f.href), href: f.href, name: f.name, label: e.label, ep: e.ep, group: f.rel, res: q, size: f.size, time: f.time, ...(s.length ? { subs: s } : {}) };
    });
    const audio = (g.name.match(/\b(Dual|Multi) Audio\b|Hindi Dubbed|English Dubbed/i) || [''])[0];
    const show = cat.depth > 0 && (g.files.length > 1 || /season|series/i.test(g.name + g.files[0].rel));
    if (show) episodes(cat, p.title, out);
    items.push({
      id: hash(host + rootHref + g.key), cat: cat.key, host, title: p.title, year: p.year, end: p.end, rank: p.rank,
      show,
      sub: g.dir.length > (g.loose ? 0 : 1) ? cleanBucket(g.dir[0]) : '',
      res, cam, audio, added, poster: pic ? pic.href : null, files: out,
    });
  }
  return items;
}
const isExtra = (s) => /\b(extras?|specials?|ova|bonus|nc(op|ed))\b/i.test(s) ? 1 : 0;
function parseNameHasText(s) { return s.replace(/[([]?(19|20)\d\d[)\]]?|\d{3,4}p|&|before/gi, '').trim().length > 2; }
