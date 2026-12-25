// The library of an added Emby server: the same lists and searches as the one of the house, filled from the server's own answers.
import fs from 'node:fs/promises'; import path from 'node:path'; import { Library } from './library.mjs'; import { Emby } from './servers.mjs'; import { maskOf } from './genres.mjs';
const CAM = /\b(hdcam|camrip|cam|hdts|telesync|hdtc|telecine|predvd)\b/i, AUDIO = /\b(dual|multi)[ ._-]*audio\b/i, traits = (n) => ({ cam: CAM.test(n), audio: (AUDIO.exec(n)?.[0] || '').replace(/[._-]+/g, ' ').replace(/\b\w/g, (c) => c.toUpperCase()) });
export class EmbyLibrary extends Library {
  constructor(config, dataDir, id, servers) { super(config, path.join(dataDir, 'server-' + id)); this.id = id; this.emby = new Emby(id, servers); }
  async sync() {
    if (this.syncing) return this.running; this.syncing = true; this.errors = [];
    this.running = (async () => {
      let changed = false;
      try {
        const l = await this.emby.sections(), now = Date.now();
        for (const { id, cat } of l) {
          const print = await this.emby.print(id), old = this.cats.get(cat.key); if (old?.print === print && old.cat.label === cat.label && now - old.at < 864e5) continue;
          const items = await this.emby.titles(id, cat, traits, maskOf); if (old) { const was = new Map(old.items.map((i) => [i.id, i])); for (const i of items) { const o = was.get(i.id); if (!o || i.count > o.count) { i.added = now; this.lastNew++; } else i.added = Math.max(i.added, o.added); } }
          this.cats.set(cat.key, { cat, host: '@' + this.id, root: '', print, at: now, items }); changed = true; this.reindex(); await this.keep(cat.key);
        }
        const keys = new Set(l.map((x) => x.cat.key)); for (const k of [...this.cats.keys()]) if (!keys.has(k)) { this.cats.delete(k); changed = true; await fs.unlink(path.join(this.dir, k + '.json')).catch(() => {}); } if (changed) this.reindex();
      } catch (e) { this.errors.push(e.message); }   // away: the old list stays
      this.lastSync = Date.now(); return changed;
    })();
    try { return await this.running; } finally { this.syncing = false; }
  }
  /** Files are asked for with each title, so the list on the disk goes without them. */
  async keep(k) { const f = path.join(this.dir, k + '.json'), e = this.cats.get(k); await fs.mkdir(this.dir, { recursive: true }); await fs.writeFile(f + '.tmp', JSON.stringify({ ...e, items: e.items.map((i) => ({ ...i, files: [], filesAt: undefined })) })); await fs.rename(f + '.tmp', f); }
  async full(id) {
    const i = this.items.get(id); if (!i) return null;
    if (!i.files.length || Date.now() - (i.filesAt || 0) > 6e5) { i.files = await this.emby.files(i); i.filesAt = Date.now(); if (!i.files.length) throw new Error('This title is no longer on the server.'); for (const f of i.files) { this.files.set(f.id, { item: i, file: f }); for (const s of f.subs) this.extSubs.set(s.id, { host: i.host, ...s }); } }
    return super.detail(id);
  }
  /** A child sees the animation in all sections: these have names of their own. */
  only() { return this.part2(); }
  part2() { if (this._kid?.version === this.version) return this._kid; const l = Object.create(this); l.cats = new Map([...this.cats].map(([k, c]) => [k, c.cat.group === 'Animation' ? c : { ...c, items: c.items.filter((i) => this.genres.of(i) & maskOf(['Animation'])) }])); l.items = new Map([...l.cats.values()].flatMap((c) => c.items).map((i) => [i.id, i])); l.version = this.version; l._home = null; l._genres = null; l.part = 'kid'; l.twins = new Map(); for (const i of l.items.values()) l.twins.has(i.twin) ? l.twins.get(i.twin).push(i) : l.twins.set(i.twin, [i]); return this._kid = l; }
}
