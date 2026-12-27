// Keeps the list of titles in step with the media servers.
import fs from 'node:fs/promises';
import path from 'node:path';
import { createHash } from 'node:crypto';
import { buildCategory, category, ORDER, SPLIT } from './parse.mjs';
import { bit } from './genres.mjs';
import { fullUrl } from './servers.mjs';

const PATTERN = '\\.[a-z0-9]{2,5}$';
const DAY = 864e5;

export class Library {
  constructor(config, dataDir) {
    this.config = config; this.dir = path.join(dataDir, 'library');
    this.cats = new Map();   // key -> { cat, host, root, print, items }
    this.items = new Map(); this.files = new Map(); this.extSubs = new Map(); this.twins = new Map(); this.words = new Set();
    this.version = 0; this.syncing = false; this.lastSync = 0; this.lastNew = 0; this.errors = [];
    this.plays = {}; this.playsFile = path.join(dataDir, 'plays.json');
  }

  async load() {
    await fs.mkdir(this.dir, { recursive: true });
    try { this.plays = JSON.parse(await fs.readFile(this.playsFile, 'utf8')); } catch {}
    for (const f of await fs.readdir(this.dir)) {
      if (!f.endsWith('.json')) continue;
      try { const c = JSON.parse(await fs.readFile(path.join(this.dir, f), 'utf8')); this.cats.set(c.cat.key, c); } catch {}
    }
    if (this.cats.size) this.reindex();
  }

  async call(host, href, body) {
    const r = await fetch(`http://${host}${href}?`, { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ action: 'get', ...body }), signal: AbortSignal.timeout(90000) });
    if (!r.ok) throw new Error(`${host} answered ${r.status}`);
    const text = await r.text();
    if (text[0] !== '{') throw new Error(`${host} did not send a list`);
    return JSON.parse(text);
  }

  async folders(host, href) {
    const { items } = await this.call(host, href, { items: { href, what: 1 } });
    return items.map((i) => i.href).filter((h) => h !== href && h.startsWith(href) && h.endsWith('/') && !h.slice(href.length, -1).includes('/'));
  }

  // The whole tree in one request; a tree that is too big for the server is asked for folder by folder.
  async tree(host, href, level = 0) {
    try { return (await this.call(host, href, { search: { href, pattern: PATTERN, ignorecase: true } })).search; } catch (e) {
      if (level > 2) throw e;
      const { items } = await this.call(host, href, { items: { href, what: 1 } });
      const kids = items.filter((i) => i.href !== href && i.href.startsWith(href) && !i.href.slice(href.length, -1).includes('/'));
      const out = kids.filter((i) => !i.href.endsWith('/'));
      for (const k of kids) if (k.href.endsWith('/')) for (const f of await this.tree(host, k.href, level + 1)) out.push(f);
      return out;
    }
  }

  async sync() {
    if (this.syncing) return this.running;
    this.syncing = true; this.errors = [];
    this.running = (async () => {
      let changed = false;
      await Promise.all(this.config.servers.map(async ({ host, root }) => {
        try {
          const roots = [];
          for (const h of await this.folders(host, root)) {
            const name = decodeURIComponent(h.slice(root.length, -1));
            if (SPLIT.test(name)) for (const k of await this.folders(host, h)) roots.push(k); else roots.push(h);
          }
          for (const r of roots) {
            try { if (await this.syncCategory(host, r)) { changed = true; this.reindex(); } } catch (e) { this.errors.push(`${decodeURIComponent(r)}: ${e.message}`); }
          }
        } catch (e) { this.errors.push(`${host}: ${e.message}`); }   // server down: the old list stays
      }));
      this.lastSync = Date.now();
      return changed;
    })();
    try { return await this.running; } finally { this.syncing = false; }
  }

  async syncCategory(host, root) {
    const cat = category(decodeURIComponent(root.split('/').at(-2)));
    const files = await this.tree(host, root);
    const old = this.cats.get(cat.key);
    if (!files.length && old?.items.length) throw new Error('empty list, kept the old one');
    const h = createHash('sha1'); for (const f of files) h.update(f.href + f.size + f.time);
    const print = 'v3' + h.digest('hex');
    if (old?.print === print) return false;
    const items = buildCategory(cat, host, root, files);
    if (old) {
      // Something that appeared since the last sync counts as uploaded now, whatever date its file carries.
      const before = new Map(old.items.map((i) => [i.id, i]));
      for (const i of items) {
        const o = before.get(i.id);
        if (!o || i.files.length > o.files.length) { i.added = Date.now(); this.lastNew++; } else i.added = Math.max(i.added, o.added);
      }
    }
    const entry = { cat, host, root, print, items };
    this.cats.set(cat.key, entry);
    const f = path.join(this.dir, cat.key + '.json');
    await fs.writeFile(f + '.tmp', JSON.stringify(entry)); await fs.rename(f + '.tmp', f);
    return true;
  }

  reindex() {
    const items = new Map(), files = new Map(), extSubs = new Map(), twins = new Map(), words = new Set();
    for (const c of this.cats.values()) for (const i of c.items) {
      items.set(i.id, i);
      i.key = norm(i.title); i.words = i.key.split(' ');
      for (const w of i.words) if (w.length > 3) words.add(w);
      for (const f of i.files) { files.set(f.id, { item: i, file: f }); for (const s of f.subs || []) extSubs.set(s.id, { host: i.host, ...s }); }
      const t = `${i.key.replace(/ /g, '')}|${i.year}`;
      if (!twins.has(t)) twins.set(t, []); twins.get(t).push(i); i.twin = t;
    }
    Object.assign(this, { items, files, extSubs, twins, words }); this.version++; this._home = null;
  }

  url(host, href) { return fullUrl(host, href); }

  categories() {
    const pos = (k) => { const i = ORDER.indexOf(k); return i < 0 ? 99 : i; };
    return [...this.cats.values()].filter((c) => c.items.length).sort((a, b) => pos(a.cat.key) - pos(b.cat.key))
      .map((c) => ({ key: c.cat.key, label: c.cat.label, group: c.cat.group, count: c.items.length }));
  }

  card(i) {
    return { id: i.id, title: i.title, year: i.year, end: i.end, cat: i.cat, catLabel: this.cats.get(i.cat)?.cat.label, res: i.res, cam: i.cam, audio: i.audio, show: i.show, n: i.count ?? i.files.length, added: i.added, rank: i.cat === 'imdb' ? i.rank : undefined, art: hashArt(i) };
  }

  // One entry per film even when it sits in several folders.
  unique(list, max, perCat = Infinity) {
    const seen = new Set(), count = {}, out = [];
    for (const i of list) {
      if (seen.has(i.twin) || (count[i.cat] || 0) >= perCat) continue;
      seen.add(i.twin); count[i.cat] = (count[i.cat] || 0) + 1; out.push(i);
      if (out.length >= max) break;
    }
    return out;
  }

  trending() {
    const now = Date.now(), year = new Date().getFullYear();
    const score = (i) => {
      const watched = (this.plays[i.id] || []).filter((t) => now - t < 30 * DAY).length;
      return Math.min(watched, 5) * 1.5 + 4 * Math.exp(-(now - i.added) / (30 * DAY)) + (i.end || i.year) - year * 1 + 1 + Math.min(this.twins.get(i.twin).length - 1, 3) * 0.6 - (i.cam ? 0.7 : 0);
    };
    return [...this.items.values()].filter((i) => i.poster && i.year && i.cat !== 'tutorial' && i.cat !== 'wrestling' && ((i.year >= year - 1) || this.plays[i.id] || (i.show && now - i.added < 20 * DAY)))
      .map((i) => [score(i), i]).sort((a, b) => b[0] - a[0]).map((x) => x[1]);
  }

  home() {
    if (this._home && Date.now() - this._homeAt < 6e4) return this._home;
    const all = [...this.items.values()], recent = (l) => l.slice().sort((a, b) => b.added - a.added);
    const trend = this.trending(), cards = (l) => l.map((i) => this.card(i));
    let hero = this.unique(trend.filter((i) => !i.cam), 11, 2); if (hero.length < 11) hero = this.unique([...hero, ...recent(all.filter((i) => i.poster && !i.cam && i.cat !== 'tutorial'))], 11);
    const rows = [
      { key: 'trending', title: 'Trending now', items: cards(this.unique(trend, 24, 5)) },
      { key: 'recent', title: 'Recently uploaded', more: '/recent', items: cards(this.unique(recent(all.filter((i) => i.cat !== 'tutorial')), 30)) },
    ];
    for (const c of this.categories()) {
      const l = this.cats.get(c.key).items;
      rows.push({ key: c.key, title: c.label, more: `/c/${c.key}`, items: cards(this.unique(c.key === 'imdb' ? l.slice().sort((a, b) => a.rank - b.rank) : recent(l), 24)) });
    }
    this._homeAt = Date.now();
    return this._home = { hero: hero.map((i) => ({ ...this.card(i), seasons: seasons(i) })), rows };
  }

  /** The choices of the filter: year or ten years, quality, two languages, no cinema recordings, genre, films or series. */
  filter({ y, r, d, nc, g, k } = {}) {
    const from = parseInt(y) || 0, ten = /s$/.test(y || ''), b = bit(g); if (!from && !+r && !d && !nc && !b && !k) return null;
    return (i) => { if (from) { const e = Math.max(i.year || 0, i.end || 0); if (ten ? e < from || i.year > from + 9 || !i.year : from < (i.year || 0) || from > e) return false; }
      return !(+r && i.res < +r) && !(d && !(i.audio || '').includes('Audio')) && !(nc && i.cam) && !(b && !(this.genres?.of(i) & b)) && !(k && !!i.show !== (k === 'show')); };
  }
  /** The library as a kids profile sees it: nothing but these sections. */
  only(keys) {
    const k = keys.join(); this._only ??= new Map(); const o = this._only.get(k); if (o?.version === this.version) return o;
    const l = Object.create(this); l.cats = new Map([...this.cats].filter(([x]) => keys.includes(x))); l.items = new Map([...this.items].filter(([, i]) => keys.includes(i.cat))); l.version = this.version; l._home = null; l.part = k;
    l.twins = new Map(); for (const i of l.items.values()) l.twins.has(i.twin) ? l.twins.get(i.twin).push(i) : l.twins.set(i.twin, [i]); this._only.set(k, l); return l;
  }
  /** Something for tonight; like the title [like] when the person has watched a few things. */
  random(cat, f, like, not) { const ok = this.filter(f), l = [...(cat ? this.cats.get(cat)?.items || [] : this.items.values())].filter((i) => i.poster && !['tutorial', 'wrestling'].includes(i.cat) && !not?.has(i.id) && (!ok || ok(i))), good = l.filter((i) => !i.cam && i.res >= 720 && (cat || like || !i.show)), a = this.items.get(like), near = a ? good.filter((i) => i.cat === a.cat && i.show === a.show && Math.abs(i.year - a.year) <= 6) : [], p = near.length > 5 ? near : good.length ? good : l; return { id: p.length ? p[Math.floor(Math.random() * p.length)].id : '' }; }

  list({ cat, sub, sort = 'recent', page = 0, size = 60, ...f }) {
    let l = cat ? this.cats.get(cat)?.items || [] : [...this.items.values()].filter((i) => i.cat !== 'tutorial');
    const subs = cat ? [...new Set(l.map((i) => i.sub).filter(Boolean))].sort((a, b) => (/^\d{4}/.test(a) && /^\d{4}/.test(b) ? b.localeCompare(a) : a.localeCompare(b))) : [];
    if (sub) l = l.filter((i) => i.sub === sub);
    const years = [...new Set(l.map((i) => i.year).filter(Boolean))].sort((a, b) => b - a), ok = this.filter(f); if (ok) l = l.filter(ok);
    const by = { recent: (a, b) => b.added - a.added, title: (a, b) => a.title.localeCompare(b.title, 'en', { numeric: true }), year: (a, b) => (b.year || 0) - (a.year || 0) || b.added - a.added, rank: (a, b) => (a.rank || 999) - (b.rank || 999) };
    l = l.slice().sort(by[sort] || by.recent);
    if (!cat) l = this.unique(l, ok ? Infinity : 600);
    return { total: l.length, subs, years, items: l.slice(page * size, (page + 1) * size).map((i) => this.card(i)) };
  }

  search(q, cat, limit = 60, f) {
    let terms = norm(q).split(' ').filter(Boolean);
    if (!terms.length) return { total: 0, items: [] };
    let pool = cat ? this.cats.get(cat)?.items || [] : [...this.items.values()]; const ok = this.filter(f); if (ok) pool = pool.filter(ok);
    let hits = match(pool, terms), fixed;
    if (!hits.length) {   // spelling help: swap each unknown word for the closest one that exists
      const t2 = terms.map((t) => (t.length < 4 || this.words.has(t) ? t : closest(t, this.words) || t));
      if (t2.join() !== terms.join()) { hits = match(pool, t2); if (hits.length) fixed = t2.join(' '); }
    }
    hits.sort((a, b) => b[0] - a[0] || (b[1].year || 0) - (a[1].year || 0));
    const l = this.unique(hits.map((h) => h[1]), Infinity);
    return { total: l.length, fixed, items: l.slice(0, limit).map((i) => this.card(i)) };
  }

  detail(id) {
    const i = this.items.get(id); if (!i) return null;
    const c = this.cats.get(i.cat);
    const groups = [];
    for (const f of i.files) {
      let g = groups.at(-1); if (!g || g.name !== f.group) groups.push(g = { name: f.group, files: [] });
      g.files.push({ id: f.id, label: f.label, name: f.name, ep: f.ep, res: f.res || i.res, size: f.size, ext: f.name.split('.').pop().toLowerCase(), subs: (f.subs || []).map(({ id, name }) => ({ id, name })) });
    }
    const like = this.unique(c.items.filter((x) => x !== i && x.sub === i.sub && x.poster).sort((a, b) => Math.abs((a.year || 0) - (i.year || 0)) - Math.abs((b.year || 0) - (i.year || 0)) || b.added - a.added), 18);
    return { ...this.card(i), sub: i.sub, groups, best: best(i), also: this.twins.get(i.twin).filter((x) => x !== i).map((x) => this.card(x)), like: like.map((x) => this.card(x)) };
  }

  played(id) {
    if (!this.items.has(id)) return;
    const now = Date.now(), p = (this.plays[id] || []).filter((t) => now - t < 60 * DAY);
    if (now - (p.at(-1) || 0) > 36e5) p.push(now);
    this.plays[id] = p; this._home = null;
    fs.writeFile(this.playsFile, JSON.stringify(this.plays)).catch(() => {});
  }
}

const hashArt = (i) => createHash('sha1').update(i.poster || i.files[0]?.href || i.id).digest('base64url').slice(0, 6);
const seasons = (i) => (i.parts && !i.files.length ? (i.show ? i.parts : 0) : i.show ? new Set(i.files.map((f) => f.group)).size : 0);
function best(i) {
  if (i.show || i.files.length === 1 || i.files.some((f) => /\b(cd|part|disc)[\s._-]*\d/i.test(f.name))) return i.files[0].id;
  return i.files.slice().sort((a, b) => b.res - a.res || b.size - a.size)[0].id;
}
export const norm = (s) => s.normalize('NFKD').replace(/[\u0300-\u036f]/g, '').toLowerCase().replace(/&/g, ' and ').replace(/['’`.]/g, '').replace(/[^\p{L}\p{N}]+/gu, ' ').trim();

function match(pool, terms) {
  const phrase = terms.join(' '), glued = terms.join(''), out = [];
  for (const i of pool) {
    let s = 0, ok = true;
    for (const t of terms) {
      if (i.words.includes(t)) s += 3; else if (i.words.some((w) => w.startsWith(t))) s += 2;
      else if (t.length > 2 && i.key.includes(t)) s += 1; else if (t.length === 4 && String(i.year) === t) s += 2; else { ok = false; break; }
    }
    if (!ok) { if (glued.length > 3 && i.key.replace(/ /g, '').startsWith(glued)) s = 2; else continue; }
    if (i.key === phrase) s += 20; else if (i.key.startsWith(phrase + ' ')) s += 8; else if (i.key.startsWith(phrase)) s += 6; else if (i.key.includes(phrase)) s += 3;
    s -= i.words.length * 0.1; if (!i.poster) s -= 1; if (i.cat === 'tutorial') s -= 4;
    out.push([s, i]);
  }
  return out;
}

function closest(t, words) {
  const max = t.length > 6 ? 2 : 1; let best = null, bd = max + 1;
  for (const w of words) {
    if (Math.abs(w.length - t.length) > max) continue;
    const d = distance(t, w, bd) - (w[0] === t[0] ? 0.5 : 0);
    if (d < bd) { bd = d; best = w; }
  }
  return best;
}
function distance(a, b, limit) {
  let p = Array.from({ length: b.length + 1 }, (_, i) => i), pp;
  for (let i = 1; i <= a.length; i++) {
    const c = [i]; let low = i;
    for (let j = 1; j <= b.length; j++) {
      c[j] = Math.min(p[j] + 1, c[j - 1] + 1, p[j - 1] + (a[i - 1] === b[j - 1] ? 0 : 1));
      if (i > 1 && j > 1 && a[i - 1] === b[j - 2] && a[i - 2] === b[j - 1]) c[j] = Math.min(c[j], pp[j - 2] + 1);
      if (c[j] < low) low = c[j];
    }
    if (low > limit) return 99; pp = p; p = c;
  }
  return p[b.length];
}
