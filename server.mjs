// Porda: a private film site for the DhakaFlix servers.  Start: node server.mjs
import http from 'node:http';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { pipeline } from 'node:stream';
import { fileURLToPath } from 'node:url';
import { Library } from './lib/library.mjs';
import { Media, parseSubs } from './lib/media.mjs';

const here = path.dirname(fileURLToPath(import.meta.url));
const config = JSON.parse(fs.readFileSync(path.join(here, 'config.json'), 'utf8'));
const port = +process.env.PORT || config.port, data = path.join(here, 'data'), pub = path.join(here, 'public');
const lib = new Library(config, data), media = new Media(data);
const TYPES = { '.html': 'text/html; charset=utf-8', '.js': 'text/javascript; charset=utf-8', '.css': 'text/css; charset=utf-8', '.svg': 'image/svg+xml' };

const json = (res, body, code = 200) => { res.writeHead(code, { 'Content-Type': 'application/json; charset=utf-8', 'Cache-Control': 'no-store' }); res.end(JSON.stringify(body)); };
const fail = (res, code, msg) => json(res, { error: msg }, code);
const sendFile = (res, file, type, cache) => { res.writeHead(200, { 'Content-Type': type, 'Cache-Control': cache }); fs.createReadStream(file).on('error', () => res.destroy()).pipe(res); };
const fileUrl = (id) => { const f = lib.files.get(id); return f && { ...f, url: lib.url(f.item.host, f.file.href) }; };

async function handle(req, res) {
  const u = new URL(req.url, 'http://x'), q = u.searchParams, [, a, b] = u.pathname.split('/');
  if (a === 'api') {
    if (b === 'status') return json(res, { name: config.name, version: lib.version, titles: lib.items.size, syncing: lib.syncing, lastSync: lib.lastSync, fresh: lib.lastNew, errors: lib.errors, ffmpeg: media.ready, cats: lib.categories() });
    if (b === 'home') return json(res, lib.home());
    if (b === 'list') return json(res, lib.list({ cat: q.get('cat'), sub: q.get('sub'), sort: q.get('sort') || undefined, page: +q.get('page') || 0 }));
    if (b === 'search') return json(res, lib.search(q.get('q') || '', q.get('cat'), Math.min(+q.get('limit') || 60, 300)));
    if (b === 'cards') return json(res, (q.get('ids') || '').split(',').slice(0, 200).map((i) => lib.items.get(i)).filter(Boolean).map((i) => lib.card(i)));
    const id = q.get('id');
    if (b === 'item') { const d = lib.detail(id); return d ? json(res, d) : fail(res, 404, 'This title is no longer on the server.'); }
    if (b === 'subs') { const s = media.sessions.get(id); return json(res, s ? { cues: s.cues.slice(+q.get('from') || 0), done: s.done, error: s.error } : { cues: [], done: false }); }
    if (b === 'subfile') { const s = lib.extSubs.get(id); if (!s) return fail(res, 404, 'No subtitle'); const r = await fetch(lib.url(s.host, s.href)); return json(res, parseSubs(Buffer.from(await r.arrayBuffer()))); }
    if (b === 'info' || b === 'keyframe') {
      const f = fileUrl(id); if (!f) return fail(res, 404, 'This file is no longer on the server.');
      const info = await media.probe(f.url);
      if (b === 'keyframe') return json(res, { t: q.get('x') !== '1' && media.copies(info, q.get('hevc') === '1') ? await media.keyframe(f.url, info, +q.get('t') || 0) : +q.get('t') || 0 });
      const plain = /\.(mp4|m4v|webm)$/i.test(f.file.href) && media.copies(info, false) && (!info.audio[0] || ['aac', 'mp3', 'opus', 'vorbis'].includes(info.audio[0].codec));
      return json(res, { ...info, direct: plain ? f.url : null });
    }
    if (req.method === 'POST' && b === 'sync') { lib.sync().catch(() => {}); return json(res, { ok: true }); }
    if (req.method === 'POST' && b === 'played') { lib.played(id); return json(res, { ok: true }); }
    return fail(res, 404, 'Unknown request');
  }
  if (a === 'stream') {
    const f = fileUrl(b); if (!f) return fail(res, 404, 'This file is no longer on the server.');
    const info = await media.probe(f.url); if (!info.video) return fail(res, 415, 'No video in this file.');
    if (res.destroyed) return;
    return media.stream(res, f.url, info, { start: +q.get('t') || 0, audio: +q.get('a') || 0, sub: q.has('s') ? +q.get('s') : -1, hevc: q.get('hevc') === '1', force: q.get('x') === '1', sid: q.get('sid') });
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
  if (a === 'file') {   // download: the untouched file, passed on so the browser saves it instead of playing it
    const f = fileUrl(b); if (!f) return fail(res, 404, 'This file is no longer on the server.');
    const up = http.get(f.url, { headers: { 'User-Agent': 'Porda', ...(req.headers.range ? { Range: req.headers.range } : {}), ...(req.headers['if-range'] ? { 'If-Range': req.headers['if-range'] } : {}) } }, (r) => {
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
    const i = lib.items.get(b); if (!i) return fail(res, 404, 'No picture');
    const w = [320, 640, 1600].find((x) => x >= (+q.get('w') || 320)) || 1600, art = lib.card(i).art, video = lib.url(i.host, i.files[0].href);
    let file;
    if (a === 'img' && i.poster) try { file = await media.poster(`${b}-${art}`, lib.url(i.host, i.poster), w); } catch (e) {
      // Only a picture that is really unusable is replaced by a video frame; otherwise the card asks again.
      if (!e.broken) { res.setHeader('Cache-Control', 'no-store'); return fail(res, 503, 'The media server did not send the picture.'); }
    }
    file ||= await media.frame(b, video, a === 'img' ? 640 : w);
    return sendFile(res, file, 'image/jpeg', 'public, max-age=604800');
  }
  const file = path.join(pub, path.normalize(decodeURIComponent(u.pathname)));
  if (file.startsWith(pub + path.sep) && fs.existsSync(file) && fs.statSync(file).isFile()) return sendFile(res, file, TYPES[path.extname(file)] || 'application/octet-stream', 'no-cache');
  if (path.extname(u.pathname)) return fail(res, 404, 'Not found');
  sendFile(res, path.join(pub, 'index.html'), TYPES['.html'], 'no-cache');
}

await Promise.all([lib.load(), media.init()]);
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
  await lib.sync().catch((e) => lib.errors.push(e.message));
  console.log(`Sync: ${lib.items.size} titles, ${((Date.now() - t) / 1000).toFixed(1)}s${lib.errors.length ? ', problems: ' + lib.errors.join('; ') : ''}`);
  if (media.ready) for (const h of lib.home().hero) { const i = lib.items.get(h.id); media.frame(h.id, lib.url(i.host, i.files[0].href), 1600).catch(() => {}); }
  setTimeout(tick, lib.errors.length ? 5 * 6e4 : config.syncMinutes * 6e4);
}
tick();
