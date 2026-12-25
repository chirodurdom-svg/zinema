// Rating, story and cast from themoviedb.org. The same rules as About.kt in the Android app. Without a key every answer is empty.
import fs from 'node:fs/promises'; import path from 'node:path'; import { norm } from './library.mjs';
const glue = (s) => norm(s || '').replace(/ /g, ''), yearOf = (o) => +(o.release_date || o.first_air_date || '').slice(0, 4) || 0;
export class About {
  constructor(dir, key) { this.dir = path.join(dir, 'about'); this.key = key; }
  async ask(p) { const r = await fetch(`https://api.themoviedb.org/3${p}${p.includes('?') ? '&' : '?'}api_key=${this.key}`, { signal: AbortSignal.timeout(9000) }); if (!r.ok) throw new Error('answer ' + r.status); return r.json(); }
  score(i, o) { const w = glue(i.title), names = [o.title, o.name, o.original_title, o.original_name].map(glue).filter(Boolean), y = yearOf(o); return (names.includes(w) ? 3 : w.length > 5 && names.some((n) => n.startsWith(w) || (n.length > 5 && w.startsWith(n))) ? 1 : -5) + (i.year && y && Math.abs(i.year - y) <= 1 ? 2 : i.year && y ? -2 : 0); }
  async of(i, own) {
    if (!this.key && !own) return {}; const f = path.join(this.dir, i.id + '.json');
    try { const s = await fs.stat(f); if (Date.now() - s.mtimeMs < (s.size > 5 ? 30 : 3) * 864e5) return JSON.parse(await fs.readFile(f, 'utf8')); } catch {}
    let out; try { out = (await own?.about(i).catch(() => null)) || (this.key ? await this.find(i) : {}); } catch { return {}; }
    await fs.mkdir(this.dir, { recursive: true }); await fs.writeFile(f, JSON.stringify(out)).catch(() => {}); return out;
  }
  async find(i) {
    const kind = i.show ? 'tv' : 'movie', name = encodeURIComponent(i.title.replace(/(?<=\w)-(?=\w)/g, ' ')); let hit;
    for (const y of i.year ? [`&${i.show ? 'first_air_date_year' : 'year'}=${i.year}`, ''] : ['']) { const l = (await this.ask(`/search/${kind}?include_adult=false&query=${name}${y}`)).results || []; hit = l.slice(0, 10).map((o) => [this.score(i, o), o]).sort((a, b) => b[0] - a[0])[0]; if (hit?.[0] >= 2) break; hit = null; }
    if (!hit) return {}; const d = await this.ask(`/${kind}/${hit[1].id}?append_to_response=credits`);
    return { id: d.id, rating: Math.round((d.vote_average || 0) * 10) / 10, votes: d.vote_count || 0, story: d.overview || '', minutes: d.runtime || 0, by: d.credits?.crew?.find((x) => x.job === 'Director')?.name || '', genres: (d.genres || []).slice(0, 4).map((x) => x.name), cast: (d.credits?.cast || []).slice(0, 8).map((x) => ({ name: x.name, as: x.character || '' })) };
  }
}
