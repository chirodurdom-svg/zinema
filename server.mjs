// Porda: a private film site for the DhakaFlix servers.  Start: node server.mjs
import http from 'node:http';
import https from 'node:https';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { pipeline } from 'node:stream';
import { fileURLToPath } from 'node:url';
import { Library } from './lib/library.mjs';
import { Media, parseSubs } from './lib/media.mjs';
import { Hls } from './lib/hls.mjs';
import { Genres } from './lib/genres.mjs';
import { About } from './lib/about.mjs';
import { Servers, Emby, Problem, look, signIn, sources, secretless, HOME } from './lib/servers.mjs';
import { EmbyLibrary } from './lib/embylib.mjs';

const here = path.dirname(fileURLToPath(import.meta.url));
const config = JSON.parse(fs.readFileSync(path.join(here, 'config.json'), 'utf8'));
const port = +process.env.PORT || config.port, data = process.env.PORDA_DATA || path.join(here, 'data'), pub = path.join(here, 'public');
const lib = new Library(config, data), media = new Media(data);
const hls = new Hls(path.join(data, 'hls'), media), deep = (q) => ({ 1: true, 2: 'eight' })[q.get('hevc')] || false;
if (process.env.PORDA_LAN === '0') config.lan = false;   // the Windows app: for this PC only
// Added servers, each with a library of its own. Every browser chooses for itself with src=.
fs.mkdirSync(data, { recursive: true }); const servers = new Servers(data, config), libs = new Map([[HOME, lib]]), tried = new Map();
const addLib = async (id) => { const l = new EmbyLibrary(config, data, id, servers); l.genres = lib.genres; await l.load(); libs.set(id, l); return l; };
/** The library a title or a file belongs to. */
const home = (id) => [...libs.values()].find((l) => l.items.has(id)), body = (req) => new Promise((ok, no) => { let b = ''; req.on('data', (d) => { b += d; if (b.length > 5000) { req.destroy(); no(new Error('too long')); } }); req.on('end', () => { try { ok(JSON.parse(b || '{}')); } catch (e) { no(e); } }); });
lib.genres = new Genres([path.join(here, 'genres.tsv'), path.join(here, 'android/app/src/main/assets/genres.tsv')]);
let tmdb = ''; for (const f of ['tmdb.txt', 'android/tmdb.txt']) try { tmdb ||= fs.readFileSync(path.join(here, f), 'utf8').split(/\s+/).find((x) => /^[a-f0-9]{32}$/.test(x)) || ''; } catch {}
const about = new About(data, tmdb), kids = (l, o) => (o ? l.only(['animation', 'animation-1080p', ...(o === '2' ? ['anime'] : [])]) : l), chosen = (q) => Object.fromEntries(['y', 'r', 'd', 'nc', 'g', 'k'].map((k) => [k, q.get(k) || '']));
const TYPES = { '.html': 'text/html; charset=utf-8', '.js': 'text/javascript; charset=utf-8', '.css': 'text/css; charset=utf-8', '.svg': 'image/svg+xml' };

const json = (res, body, code = 200) => { res.writeHead(code, { 'Content-Type': 'application/json; charset=utf-8', 'Cache-Control': 'no-store' }); res.end(JSON.stringify(body)); };
const fail = (res, code, msg) => json(res, { error: secretless(msg) }, code);
const sendFile = (res, file, type, cache) => { res.writeHead(200, { 'Content-Type': type, 'Cache-Control': cache }); fs.createReadStream(file).on('error', () => res.destroy()).pipe(res); };
/** Films the Windows app has downloaded: played from the disk. */
let disk = {}, diskAt = 0; const onDisk = (id) => { const f = process.env.PORDA_LOCAL; if (!f) return ''; if (Date.now() - diskAt > 1500) { diskAt = Date.now(); try { disk = JSON.parse(fs.readFileSync(f, 'utf8')); } catch { disk = {}; } } return disk[id] && fs.existsSync(disk[id]) ? disk[id] : ''; };
const fileUrl = (id) => { const f = [...libs.values()].map((l) => l.files.get(id)).find(Boolean); return f && { ...f, url: onDisk(id) || lib.url(f.item.host, f.file.href), disk: onDisk(id) }; };

async function handle(req, res) {
  const u = new URL(req.url, 'http://x'), q = u.searchParams, [, a, b] = u.pathname.split('/');
  if (a === 'intro.m4a') { const f = [path.join(here, 'intro.m4a'), path.join(here, 'android/app/src/main/assets/intro.m4a')].find((x) => fs.existsSync(x)); return f ? sendFile(res, f, 'audio/mp4', 'max-age=86400') : fail(res, 404, 'No tune'); }
  if (a === 'api') {
    const from = libs.get(q.get('src')) || lib, seen = kids(from, q.get('only'));
    if (b === 'status') return json(res, { name: config.name, server: from === lib ? 'DhakaFlix' : sources.get(from.id)?.name, src: from === lib ? HOME : from.id, servers: libs.size, version: from.version, titles: seen.items.size, syncing: from.syncing, lastSync: from.lastSync, fresh: from.lastNew, errors: from.errors.map(secretless), ffmpeg: media.ready, cats: seen.categories() });
    if (b === 'home') return json(res, seen.home());
    if (b === 'list') return json(res, seen.list({ cat: q.get('cat'), sub: q.get('sub'), sort: q.get('sort') || undefined, page: +q.get('page') || 0, ...chosen(q) }));
    if (b === 'genres') return json(res, lib.genres.page(seen));
    if (b === 'random') return json(res, seen.random(q.get('cat'), chosen(q), q.get('like'), new Set((q.get('not') || '').split(','))));
    if (b === 'about') { const i = home(q.get('id'))?.items.get(q.get('id')); return json(res, i ? await about.of(i, i.host[0] === '@' ? new Emby(i.host.slice(1), servers) : null) : {}); }
    if (b === 'search') return json(res, seen.search(q.get('q') || '', q.get('cat'), Math.min(+q.get('limit') || 60, 300), chosen(q)));
    if (b === 'cards') return json(res, (q.get('ids') || '').split(',').slice(0, 200).map((i) => seen.items.get(i)).filter(Boolean).map((i) => lib.card(i)));
    const id = q.get('id');
    if (b === 'item') { const l = seen.items.has(id) ? seen : q.get('only') ? null : home(id), d = l && (l.full ? await l.full(id) : l.detail(id)); if (d && l.id && sources.get(l.id)?.save === false) d.noload = true; return d ? json(res, d) : fail(res, 404, 'This title is no longer on the server.'); }
    if (b === 'words') { const f = fileUrl(id); if (!f) return fail(res, 404, 'No film'); media.words(f.url, await media.probe(f.url), +q.get('s') || 0, +q.get('t') || 0, String(q.get('sid')).slice(0, 40)); return json(res, { ok: true }); }
    if (b === 'subs') { const s = media.sessions.get(id); if (s) s.asked = Date.now(); return json(res, s ? { cues: s.cues.slice(+q.get('from') || 0), done: s.done, error: s.error } : { cues: [], done: false }); }
    if (b === 'subfile') { const s = [...libs.values()].map((l) => l.extSubs.get(id)).find(Boolean); if (!s) return fail(res, 404, 'No subtitle'); const r = await fetch(lib.url(s.host, s.href)); return json(res, parseSubs(Buffer.from(await r.arrayBuffer()))); }
    if (b === 'info' || b === 'keyframe') {
      const f = fileUrl(id); if (!f) return fail(res, 404, 'This file is no longer on the server.');
      const info = await media.probe(f.url);
      if (b === 'keyframe') return json(res, { t: q.get('x') !== '1' && media.copies(info, deep(q)) ? await media.keyframe(f.url, info, +q.get('t') || 0) : +q.get('t') || 0 });
      const plain = /\.(mp4|m4v|webm)$/i.test(f.file.name) && media.copies(info, false) && (!info.audio[0] || ['aac', 'mp3', 'opus', 'vorbis'].includes(info.audio[0].codec));
      return json(res, { ...info, direct: plain ? (f.disk ? '/disk/' + id : f.item.host[0] === '@' ? '/via/' + id : f.url) : null });
    }
    if (b === 'servers') return json(res, await servers.json());
    if (req.method === 'POST' && b?.startsWith('server-')) {
      // Only our own pages can send this type, so another website cannot add or remove servers here.
      if (!/^application\/json/.test(req.headers['content-type'] || '')) return fail(res, 400, 'Not understood'); const o = await body(req);
      if (b === 'server-try') try {
        const s = await signIn(await look(String(o.url || '')), String(o.user || ''), String(o.pass || ''), servers.device), had = sources.get(s.id); let n; sources.set(s.id, s); try { n = await new Emby(s.id, servers).count(); } finally { had ? sources.set(s.id, had) : sources.delete(s.id); }
        if (!n) throw new Problem(`${s.name} answers, but this user sees no films there.`); const key = Math.random().toString(36).slice(2); tried.clear(); tried.set(key, s); return json(res, { key, name: s.name, user: s.user, count: n, downloads: s.save, known: !!had });
      } catch (e) { return json(res, { error: e instanceof Problem ? e.message : 'The server gave an answer that could not be read.' }); }
      if (b === 'server-save') { const s = tried.get(o.key); if (!s) return fail(res, 400, 'Check the server first.'); tried.clear(); servers.put(s); const l = libs.get(s.id) || await addLib(s.id); l.sync().catch(() => {}); return json(res, { id: s.id }); }
      if (b === 'server-remove') { if (o.id === HOME || !servers.remove(o.id)) return fail(res, 400, 'This server cannot be removed.'); libs.delete(o.id); fs.rmSync(path.join(data, 'server-' + o.id.replace(/\W/g, '')), { recursive: true, force: true }); return json(res, { ok: true }); }
    }
    if (req.method === 'POST' && b === 'sync') { from.sync().catch(() => {}); return json(res, { ok: true }); }
    if (req.method === 'POST' && b === 'played') { home(id)?.played(id); return json(res, { ok: true }); }
    return fail(res, 404, 'Unknown request');
  }
  if (a === 'hls') {   // for iPhones: /hls/FILE/AUDIO/VIEWER/CLEAN/index.m3u8 and 0.ts, 1.ts ... beside it, see lib/hls.mjs
    const [, , , audio = '0', sid = '', clean = '0', name = ''] = u.pathname.split('/'), f = fileUrl(b); if (!f) return fail(res, 404, 'This file is no longer on the server.');
    const info = await media.probe(f.url); if (!info.video || !/^[\w-]{1,40}$/.test(sid)) return fail(res, 415, 'No video in this file.');
    if (name === 'index.m3u8') { res.writeHead(200, { 'Content-Type': 'application/vnd.apple.mpegurl', 'Cache-Control': 'no-store' }); return res.end(hls.list(info)); }
    const n = /^(\d{1,5})\.ts$/.exec(name); if (!n) return fail(res, 404, 'Not here');
    let p; try { p = await hls.part([b, audio, sid, clean].join('-'), f.url, info, +audio || 0, Math.min(100, +clean || 0), +n[1], () => res.destroyed); } catch (e) { return fail(res, 404, secretless(e.message)); }
    if (res.destroyed) return; if (!p) return fail(res, 404, 'Moved on'); const size = fs.statSync(p).size; res.writeHead(200, { 'Content-Type': 'video/mp2t', 'Content-Length': size, 'Cache-Control': 'no-store' }); return void pipeline(fs.createReadStream(p), res, () => {});
  }
  if (a === 'stream') {
    const f = fileUrl(b); if (!f) return fail(res, 404, 'This file is no longer on the server.');
    const info = await media.probe(f.url); if (!info.video) return fail(res, 415, 'No video in this file.');
    if (res.destroyed) return;
    return media.stream(res, f.url, info, { start: +q.get('t') || 0, audio: +q.get('a') || 0, sub: q.has('s') ? +q.get('s') : -1, hevc: deep(q), force: q.get('x') === '1', sid: q.get('sid') });
  }
  if (a === 'app' || a === 'app-old') {   // the Android app, for installing on a phone in the house
    let f = ''; try { f = path.join(here, 'apk', path.basename(JSON.parse(fs.readFileSync(path.join(here, 'apk', 'version.json'), 'utf8'))[a === 'app' ? 'arm64' : 'arm'].file)); } catch {}
    if (!f || !fs.existsSync(f)) return fail(res, 404, 'The app has not been built yet.');
    res.writeHead(200, { 'Content-Type': 'application/vnd.android.package-archive', 'Content-Length': fs.statSync(f).size, 'Content-Disposition': `attachment; filename="${path.basename(f)}"`, 'Cache-Control': 'no-store' });
    return void fs.createReadStream(f).on('error', () => res.destroy()).pipe(res);
  }
  if (a === 'host') {   // the setup for making another PC a host
    const f = path.join(here, 'host-kit', 'Porda-Host.zip'); if (!fs.existsSync(f)) return fail(res, 404, 'The setup has not been packed yet.');
    res.writeHead(200, { 'Content-Type': 'application/zip', 'Content-Length': fs.statSync(f).size, 'Content-Disposition': 'attachment; filename="Zinema-Host.zip"', 'Cache-Control': 'no-store' });
    return void fs.createReadStream(f).on('error', () => res.destroy()).pipe(res);
  }
  if (a === 'disk') {
    const f = onDisk(b); if (!f) return fail(res, 404, 'This file is no longer on this PC.');
    const n = fs.statSync(f).size, m = /bytes=(\d*)-(\d*)/.exec(req.headers.range || ''), from = m ? (m[1] ? +m[1] : Math.max(0, n - +m[2])) : 0, to = m && m[1] && m[2] ? Math.min(+m[2], n - 1) : n - 1;
    if (from >= n) { res.writeHead(416, { 'Content-Range': `bytes */${n}` }); return res.end(); }
    res.writeHead(m ? 206 : 200, { 'Content-Type': /\.webm$/i.test(f) ? 'video/webm' : 'video/mp4', 'Accept-Ranges': 'bytes', 'Content-Length': to - from + 1, ...(m ? { 'Content-Range': `bytes ${from}-${to}/${n}` } : {}) });
    return void pipeline(fs.createReadStream(f, { start: from, end: to }), res, () => {});
  }
  if (a === 'peek') {   // a small picture from inside a film, for the time bar
    const f = fileUrl(b); if (!f) return fail(res, 404, 'No picture'); const buf = await media.peek(f.url, Math.max(0, Math.floor(+q.get('t') || 0))); if (!buf?.length) return fail(res, 404, 'No picture'); res.writeHead(200, { 'Content-Type': 'image/jpeg', 'Cache-Control': 'private, max-age=3600' }); return res.end(buf);
  }
  if (a === 'via') {   // a film of an added server: passed on, so that its pass stays here
    const f = fileUrl(b); if (!f) return fail(res, 404, 'This file is no longer on the server.'); const u = lib.url(f.item.host, f.file.href);
    const up = (u.startsWith('https') ? https : http).get(u, { headers: { 'User-Agent': 'Zinema', ...(req.headers.range ? { Range: req.headers.range } : {}) } }, (r) => { const h = { 'Content-Type': r.headers['content-type'] || 'video/mp4', 'Accept-Ranges': 'bytes' }; for (const k of ['content-length', 'content-range']) if (r.headers[k]) h[k] = r.headers[k]; res.writeHead(r.statusCode, h); pipeline(r, res, () => {}); });
    up.on('error', () => (res.headersSent ? res.destroy() : fail(res, 502, 'The media server did not answer.'))); return void res.on('close', () => up.destroy());
  }
  if (a === 'file') {   // download: the untouched file, passed on so the browser saves it instead of playing it
    const f = fileUrl(b); if (!f) return fail(res, 404, 'This file is no longer on the server.');
    const far = lib.url(f.item.host, f.file.href); if (f.item.host[0] === '@' && sources.get(f.item.host.slice(1))?.save === false) return fail(res, 403, 'This server does not allow downloads.');
    const up = (far.startsWith('https') ? https : http).get(far, { headers: { 'User-Agent': 'Porda', ...(req.headers.range ? { Range: req.headers.range } : {}), ...(req.headers['if-range'] ? { 'If-Range': req.headers['if-range'] } : {}) } }, (r) => {
      if (r.statusCode >= 400 && r.statusCode !== 416) { r.resume(); return fail(res, 502, 'The media server did not send this file.'); }
      const h = { 'Content-Type': 'application/octet-stream', 'Accept-Ranges': 'bytes', 'Content-Disposition': `attachment; filename="${f.file.name.replace(/[^\x20-\x7e]|["\\]/g, '_')}"; filename*=UTF-8''${encodeURIComponent(f.file.name).replace(/['()*]/g, (c) => '%' + c.charCodeAt(0).toString(16).toUpperCase())}` };
      for (const k of ['content-length', 'content-range', 'last-modified', 'etag']) if (r.headers[k]) h[k] = r.headers[k];
      res.writeHead(r.statusCode, h); pipeline(r, res, () => {});
    });
    up.on('error', () => (res.headersSent ? res.destroy() : fail(res, 502, 'The media server did not answer.')));
    res.on('close', () => up.destroy());
    return;
  }
  if (a === 'img' || a === 'frame') {
    const i = home(b)?.items.get(b); if (!i) return fail(res, 404, 'No picture');
    const w = [320, 640, 1600].find((x) => x >= (+q.get('w') || 320)) || 1600, art = lib.card(i).art, video = i.files[0] && lib.url(i.host, i.files[0].href);
    let file;
    if (a === 'img' && i.poster) try { file = await media.poster(`${b}-${art}`, lib.url(i.host, i.poster), w); } catch (e) {
      // Only a picture that is really unusable is replaced by a video frame; otherwise the card asks again.
      if (!e.broken) { res.setHeader('Cache-Control', 'no-store'); return fail(res, 503, 'The media server did not send the picture.'); }
    }
    if (!file && !video) return fail(res, 404, 'No picture');
    file ||= await media.frame(b, video, a === 'img' ? 640 : w);
    return sendFile(res, file, 'image/jpeg', 'public, max-age=604800');
  }
  const file = path.join(pub, path.normalize(decodeURIComponent(u.pathname)));
  if (file.startsWith(pub + path.sep) && fs.existsSync(file) && fs.statSync(file).isFile()) return sendFile(res, file, TYPES[path.extname(file)] || 'application/octet-stream', 'no-cache');
  if (path.extname(u.pathname)) return fail(res, 404, 'Not found');
  sendFile(res, path.join(pub, 'index.html'), TYPES['.html'], 'no-cache');
}

await Promise.all([lib.load(), media.init(), ...[...sources.keys()].map(addLib)]);
if (!media.ready) console.log('ffmpeg was not found: films that need converting will not play.');
const server = http.createServer((req, res) => handle(req, res).catch((e) => { if (res.headersSent) res.destroy(); else fail(res, 502, e.message.split('\n')[0]); }));
server.requestTimeout = 0;
server.on('error', (e) => { console.error(e.code === 'EADDRINUSE' ? `Port ${port} is in use: ${config.name} is probably already running.` : e.message); process.exit(1); });
server.listen(port, config.lan ? '0.0.0.0' : '127.0.0.1', () => {
  console.log(`${config.name}: http://localhost:${port}  (${lib.items.size} titles)`);
  if (config.lan) for (const n of Object.values(os.networkInterfaces()).flat()) if (n.family === 'IPv4' && !n.internal && !n.address.startsWith('169.254.')) console.log(`Phone or TV on the same Wi-Fi: http://${n.address}:${port}`);
});

async function tick() {
  const t = Date.now();
  for (const l of libs.values()) if (l !== lib) l.sync().catch(() => {});
  await lib.sync().catch((e) => lib.errors.push(e.message));
  console.log(`Sync: ${lib.items.size} titles, ${((Date.now() - t) / 1000).toFixed(1)}s${lib.errors.length ? ', problems: ' + lib.errors.join('; ') : ''}`);
  if (media.ready) for (const h of lib.home().hero) { const i = lib.items.get(h.id); media.frame(h.id, lib.url(i.host, i.files[0].href), 1600).catch(() => {}); }
  setTimeout(tick, lib.errors.length ? 5 * 6e4 : config.syncMinutes * 6e4);
}
tick();
