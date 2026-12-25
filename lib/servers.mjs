// The servers films come from. The first is the one of the house network; Emby servers can be added. The same rules as Servers.kt and Emby.kt in the Android app.
import fs from 'node:fs'; import path from 'node:path'; import net from 'node:net'; import { randomBytes, createHash } from 'node:crypto';
export const HOME = 'main', sources = new Map();
/** The full address of a file. The host "@id" is an added server: its address and pass are filled in here and nowhere else. */
export const fullUrl = (host, href) => { if (host[0] !== '@') return `http://${host}${href}`; const s = sources.get(host.slice(1)); return s ? `${s.url}${href}${href.includes('?') ? '&' : '?'}api_key=${s.token}` : 'http://server.removed.invalid/'; };
export const secretless = (s) => String(s).replace(/api_key=[^&\s"']+/g, 'api_key=…');
export class Problem extends Error {}
const hash = (s) => createHash('sha1').update(s).digest('base64url').slice(0, 11);
const SKIP = new Set(['music', 'books', 'livetv', 'playlists', 'boxsets', 'photos', 'games', 'musicvideos', 'audiobooks', 'homevideos', 'folders', 'channels']);

export function addresses(typed) {
  const t = typed.trim().replace(/[#?].*$/, '').replace(/\/+$/, '').replace(/\/web\/index\.html$|\/web$/, '').replace(/\/emby$/, '').replace(/\/+$/, ''); if (!t || /\s/.test(t)) return [];
  const full = /^https?:\/\//i.test(t) ? [t] : t.includes('://') ? [] : ['http://' + t, 'https://' + t], port = full.filter((x) => /^http:/i.test(x) && !/\/\/[^/]*:\d+/.test(x)).map((x) => x.replace(/^(http:\/\/[^/]+)/i, '$1:8096')); return [...full, ...port].flatMap((x) => [x + '/emby', x]);
}
async function open(base, ms = 6000) { const r = await fetch(base + '/System/Info/Public', { signal: AbortSignal.timeout(ms) }); if (!r.ok) throw new Error('heard'); let o; try { o = JSON.parse((await r.text()).slice(0, 200000)); } catch { throw new Error('heard'); } if (!o.Id || !o.Version) throw new Error('heard'); return { base, name: o.ServerName || 'Emby' }; }
export async function look(typed) {
  const l = addresses(typed); if (!l.length) throw new Problem('This is not an address. Type it like 192.168.1.5:8096'); let heard = false;
  const all = await Promise.all(l.map((a) => open(a).catch((e) => { if (e.message === 'heard') heard = true; }))), f = all.find(Boolean); if (f) return f;
  throw new Problem(heard ? 'This kind of server is not supported yet. Emby and Jellyfin work.' : 'This server does not answer on this Wi-Fi.');
}
const who = (d) => `MediaBrowser Client="Zinema", Device="Zinema", DeviceId="${d}", Version="1"`;
export async function signIn(f, user, pass, device, id) {
  let name = user.trim();
  if (!name) { let a = []; try { const r = await fetch(f.base + '/Users/Public', { signal: AbortSignal.timeout(8000) }); if (r.ok) a = await r.json(); } catch {} const o = a.filter((x) => x.HasPassword === false).map((x) => x.Name); name = o.length === 1 ? o[0] : o.find((x) => /guest/i.test(x)); if (!name) throw new Problem(o.length ? `Type a user name: ${o.slice(0, 6).join(', ')}` : 'This server asks who you are. Type a user name.'); }
  const r = await fetch(f.base + '/Users/AuthenticateByName', { method: 'POST', headers: { 'Content-Type': 'application/json', 'X-Emby-Authorization': who(device), Authorization: who(device) }, body: JSON.stringify({ Username: name, Pw: pass }), signal: AbortSignal.timeout(12000) });
  if ([400, 401, 403].includes(r.status)) throw new Problem(pass ? 'The user name or the password is wrong.' : 'This user needs a password, or the name is wrong.'); if (!r.ok) throw new Error('answer ' + r.status);
  const o = await r.json(), may = o.User.Policy || {}; if (may.EnableMediaPlayback === false) throw new Problem('This user may not play anything on this server.');
  return { id: id || hash('emby' + f.base + o.User.Id).replace(/[-_]/g, 'x'), name: f.name, kind: 'emby', url: f.base, user: name, uid: o.User.Id, token: o.AccessToken, save: may.EnableContentDownloading !== false, open: !pass };
}
const knock = (host) => new Promise((ok) => { const s = net.connect({ host, port: 80 }); const end = (x) => { s.destroy(); ok(x); }; s.setTimeout(1500, () => end(false)); s.on('connect', () => end(true)); s.on('error', () => end(false)); });

export class Servers {
  constructor(dir, config) { this.file = path.join(dir, 'servers.json'); this.config = config; let o = {}; try { o = JSON.parse(fs.readFileSync(this.file, 'utf8')); } catch {} this.device = o.device || randomBytes(8).toString('hex'); for (const s of o.list || []) sources.set(s.id, s); }
  write() { fs.writeFileSync(this.file + '.tmp', JSON.stringify({ device: this.device, list: [...sources.values()] })); fs.renameSync(this.file + '.tmp', this.file); }
  put(s) { sources.set(s.id, s); this.write(); }
  remove(id) { const had = sources.delete(id); if (had) this.write(); return had; }
  async json() {
    const home = Promise.all(this.config.servers.map((s) => knock(s.host))).then((l) => l.some(Boolean)), list = [...sources.values()], on = await Promise.all([home, ...list.map((s) => open(s.url, 3000).then(() => true, () => false))]);
    return { servers: [{ id: HOME, name: 'DhakaFlix', url: '', user: '', fixed: true, on: on[0] }, ...list.map((s, i) => ({ id: s.id, name: s.name, url: s.url.replace(/\/emby$/, ''), user: s.user, fixed: false, on: on[i + 1] }))] };
  }
}

/** Asks one Emby server. */
export class Emby {
  constructor(id, servers) { this.id = id; this.servers = servers; }
  get s() { const s = sources.get(this.id); if (!s) throw new Error('This server was removed.'); return s; }
  async ask(p, again = true) {
    const r = await fetch(this.s.url + p, { headers: { 'X-Emby-Token': this.s.token, Accept: 'application/json' }, signal: AbortSignal.timeout(60000) });
    if (r.status === 401 && again) { await r.body?.cancel(); if (!this.s.open) throw new Problem(`${this.s.name} asks you to sign in again. Remove it and add it once more.`); const n = await signIn({ base: this.s.url, name: this.s.name }, this.s.user, '', this.servers.device, this.id); this.servers.put(n); return this.ask(p, false); }
    if (!r.ok) throw new Error(`${this.s.name} answered ${r.status}`); return r.json();
  }
  get me() { return '/Users/' + this.s.uid; }
  async count() { return (await this.ask(`${this.me}/Items?Recursive=true&IncludeItemTypes=Movie,Series&Limit=1&EnableImages=false`)).TotalRecordCount || 0; }
  async sections() { return ((await this.ask(this.me + '/Views')).Items || []).filter((v) => !SKIP.has((v.CollectionType || '').toLowerCase()) && v.Type !== 'Channel').map((v) => { const kind = (v.CollectionType || '').toLowerCase(); return { id: v.Id, cat: { key: 'e' + hash(this.id + v.Id).replace(/[-_]/g, '').slice(0, 9), label: v.Name, group: /anim|cartoon/i.test(v.Name) ? 'Animation' : kind === 'tvshows' ? 'Series' : 'Movies', depth: kind === 'tvshows' ? 1 : 0 } }; }); }
  async print(id) { const o = await this.ask(`${this.me}/Items?ParentId=${id}&Recursive=true&IncludeItemTypes=Movie,Episode,Video&SortBy=DateCreated&SortOrder=Descending&Limit=1&Fields=DateCreated&EnableImages=false&EnableUserData=false`), x = o.Items?.[0]; return hash(`${o.TotalRecordCount} ${x?.Id} ${x?.DateCreated}`); }
  async titles(id, cat, traits, mask) {
    const out = [];
    for (let at = 0; at < 200000;) {   // the number of episodes only comes along when the user data is asked for too
      const o = await this.ask(`${this.me}/Items?ParentId=${id}&Recursive=true&IncludeItemTypes=Movie,Series,Video&Fields=DateCreated,ProductionYear,EndDate,RecursiveItemCount,ChildCount,Genres,Path,Width,Height&EnableImageTypes=Primary&ImageTypeLimit=1&SortBy=SortName&SortOrder=Ascending&StartIndex=${at}&Limit=400`), l = o.Items || [];
      for (const x of l) { const name = (x.Name || '').trim(); if (!x.Id || !name) continue; const show = x.Type === 'Series', pic = x.ImageTags?.Primary, t = traits((x.Path || '').split(/[\\/]/).pop());
        out.push({ id: hash(this.id + '/' + x.Id), item: x.Id, cat: cat.key, host: '@' + this.id, title: name, year: x.ProductionYear || null, end: show ? +(x.EndDate || '').slice(0, 4) || null : null, rank: 0, show, sub: '', res: res(x.Width, x.Height), cam: t.cam, audio: t.audio, added: Date.parse(x.DateCreated) || 0, poster: pic ? `/Items/${x.Id}/Images/Primary?tag=${encodeURIComponent(pic)}&maxWidth=1080&quality=90` : '', genre: mask(x.Genres || []), count: show ? Math.max(1, x.RecursiveItemCount || 0) : 1, parts: show ? Math.max(1, x.ChildCount || 0) : 1, files: [] }); }
      at += l.length; if (!l.length || at >= o.TotalRecordCount) break;
    }
    return out;
  }
  async files(i) {
    if (!i.show) return this.videos(await this.ask(`${this.me}/Items/${i.item}?Fields=MediaSources`), i.title, '', '', null);
    const l = (await this.ask(`/Shows/${i.item}/Episodes?UserId=${this.s.uid}&Fields=MediaSources,Path&EnableUserData=false&EnableImages=false`)).Items || [], two = (n) => String(n).padStart(2, '0');
    return l.filter((e) => e.LocationType !== 'Virtual' && e.MediaSources?.length).flatMap((e) => { const s = e.ParentIndexNumber, n = e.IndexNumber; return this.videos(e, i.title + (s != null && n != null ? ` S${two(s)}E${two(n)}` : ' ' + e.Name), s > 0 ? 'Season ' + two(s) : s === 0 ? 'Specials' : e.SeasonName || '', s > 0 && n != null ? `Season ${s} Episode ${n}` : e.Name, n ?? null); });
  }
  videos(o, name, group, label, ep) {
    return (o.MediaSources || []).map((m) => { const item = m.ItemId || o.Id, ext = (m.Container || 'mkv').split(',')[0].replace(/\W/g, '').slice(0, 5), st = m.MediaStreams || [], v = st.find((x) => x.Type === 'Video'), f = (m.Path || '').split(/[\\/]/).pop() || `${name}.${ext}`;
      const subs = st.filter((x) => x.Type === 'Subtitle' && x.IsExternal && x.IsTextSubtitleStream).map((x) => { const k = /^(ass|ssa)$/i.test(x.Codec) ? 'ass' : 'srt', href = `/Videos/${item}/${encodeURIComponent(m.Id)}/Subtitles/${x.Index}/Stream.${k}`; return { id: hash(this.id + href), name: x.DisplayTitle || x.Language || 'Subtitle', href }; });
      return { id: hash(`${this.id}/${item}/${m.Id}`), href: `/Videos/${item}/stream.${ext}?Static=true&MediaSourceId=${encodeURIComponent(m.Id)}`, name: f.includes('.') ? f : `${f}.${ext}`, label: label || m.Name || name, ep, group, res: v ? res(v.Width, v.Height) : res(o.Width, o.Height), size: m.Size || 0, subs }; });
  }
  async about(i) {
    const o = await this.ask(`${this.me}/Items/${i.item}?Fields=People,Overview,Genres,CommunityRating`); if (!o.Overview) return null; const p = o.People || [];
    return { rating: Math.round((o.CommunityRating || 0) * 10) / 10, votes: o.CommunityRating ? 100 : 0, story: o.Overview.replace(/<[^>]+>/g, ' ').trim(), minutes: i.show ? 0 : Math.floor((o.RunTimeTicks || 0) / 6e8), by: p.find((x) => x.Type === 'Director')?.Name || '', genres: (o.Genres || []).slice(0, 4), cast: p.filter((x) => x.Type === 'Actor').slice(0, 8).map((x) => ({ name: x.Name, as: x.Role || '' })), from: this.s.name };
  }
}
/** How sharp a picture is by its size; wide films are lower than their class. */
export const res = (w = 0, h = 0) => { const x = Math.max(h, (w * 9) / 16); return x ? [2160, 1080, 720, 576, 480].find((n) => x >= n * 0.93) || 0 : 0; };
