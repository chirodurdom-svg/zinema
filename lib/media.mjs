// Everything that needs ffmpeg: file info, playback conversion, pictures.
import { spawn } from 'node:child_process';
import fs from 'node:fs/promises';
import path from 'node:path';

const NET = ['-reconnect', '1', '-reconnect_on_network_error', '1', '-reconnect_delay_max', '5', '-rw_timeout', '30000000'];
export const net = (u) => (/^https?:/.test(u) ? NET : []);   // a file on this PC knows no network
const TEXT_SUBS = new Set(['subrip', 'ass', 'ssa', 'mov_text', 'webvtt', 'text']);

function run(cmd, args, { timeout = 30000, input } = {}) {
  return new Promise((ok, no) => {
    const p = spawn(cmd, args, { windowsHide: true, stdio: [input ? 'pipe' : 'ignore', 'pipe', 'pipe'] }), out = []; let err = '';
    const t = setTimeout(() => p.kill('SIGKILL'), timeout);
    p.stdout.on('data', (d) => out.push(d)); p.stderr.on('data', (d) => { err = (err + d).slice(-2000); });
    if (input) { p.stdin.on('error', () => {}); p.stdin.end(input); }
    p.on('error', no);
    p.on('close', (c) => { clearTimeout(t); c === 0 ? ok(Buffer.concat(out)) : no(new Error(err.trim() || `${cmd} stopped (${c})`)); });
  });
}

export class Media {
  constructor(dataDir) { this.thumbs = path.join(dataDir, 'pictures'); this.info = new Map(); this.lines = { poster: { max: 8, busy: 0, wait: [] }, frame: { max: 3, busy: 0, wait: [] }, peek: { max: 2, busy: 0, wait: [] } }; this.making = new Map(); this.sessions = new Map(); }

  async init() {
    await fs.mkdir(this.thumbs, { recursive: true });
    try { await run('ffmpeg', ['-v', 'error', '-version']); await run('ffprobe', ['-v', 'error', '-version']); this.ready = true; } catch { this.ready = false; return; }
    this.encoder = ['-c:v', 'libx264', '-preset', 'veryfast', '-crf', '21'];
    for (const [name, args] of [['h264_nvenc', ['-preset', 'p4', '-cq', '23', '-b:v', '0']], ['h264_qsv', ['-global_quality', '23']], ['h264_amf', ['-quality', 'balanced']]]) {
      try { await run('ffmpeg', ['-v', 'error', '-f', 'lavfi', '-i', 'color=black:s=640x360:d=0.2', '-pix_fmt', 'yuv420p', '-c:v', name, ...args, '-f', 'null', '-']); this.encoder = ['-c:v', name, ...args]; break; } catch {}
    }
  }

  async probe(url) {
    if (this.info.has(url)) return this.info.get(url);
    const j = JSON.parse(await run('ffprobe', ['-v', 'error', ...net(url), '-show_entries', 'format=duration:stream=index,codec_type,codec_name,profile,pix_fmt,width,height,channels:stream_tags=language,title:stream_disposition=default,attached_pic', '-of', 'json', '-i', url]));
    const v = j.streams.find((s) => s.codec_type === 'video' && !s.disposition?.attached_pic && !['png', 'mjpeg'].includes(s.codec_name)) || j.streams.find((s) => s.codec_type === 'video');
    const pick = (s) => ({ index: s.index, codec: s.codec_name, lang: s.tags?.language, title: s.tags?.title, channels: s.channels, def: !!s.disposition?.default });
    const info = {
      duration: +j.format.duration || 0,
      video: v && { index: v.index, codec: v.codec_name, pix: v.pix_fmt, w: v.width, h: v.height },
      audio: j.streams.filter((s) => s.codec_type === 'audio').map(pick),
      subs: j.streams.filter((s) => s.codec_type === 'subtitle' && TEXT_SUBS.has(s.codec_name)).map(pick),
    };
    if (this.info.size > 2000) this.info.clear();
    this.info.set(url, info);
    return info;
  }

  // Can the browser take the picture as it is?
  copies(info, hevc) {
    const v = info.video; if (!v) return false;
    return (v.codec === 'h264' && ['yuv420p', 'yuvj420p'].includes(v.pix)) || (hevc && v.codec === 'hevc' && (v.pix === 'yuv420p' || (hevc !== 'eight' && v.pix === 'yuv420p10le')));
  }

  // Copied video can only start on a key frame: find the one just before t.
  async keyframe(url, info, t) {
    if (t <= 0) return 0;
    try {
      const out = String(await run('ffprobe', ['-v', 'error', ...net(url), '-select_streams', String(info.video.index), '-read_intervals', `${t}%+#1`, '-show_entries', 'packet=pts_time', '-of', 'csv=p=0', '-i', url], { timeout: 15000 }));
      const k = parseFloat(out); return k >= 0 && k <= t + 1 ? k : t;
    } catch { return t; }
  }

  stream(res, url, info, { start = 0, audio = 0, sub = -1, hevc = false, force = false, sid }) {
    const copy = !force && this.copies(info, hevc), a = info.audio[audio], s = info.subs[sub];
    const args = ['-hide_banner', '-v', 'error', '-nostdin'];
    if (!copy) args.push('-hwaccel', 'auto');
    // ffmpeg looks 3/23 s before the asked time when a film has B-frames. Ask that much later, or it lands on the
    // key frame before the right one; the same amount is put back into the output times.
    const nudge = copy && start > 0 ? 0.14 : 0, back = nudge ? ['-output_ts_offset', String(nudge)] : [];
    if (start > 0) args.push('-ss', (start + nudge).toFixed(3));
    if (copy) args.push('-noaccurate_seek');
    args.push(...net(url), '-i', url, '-map', `0:${info.video.index}`);
    if (a) args.push('-map', `0:${a.index}`);
    if (copy) { args.push('-c:v', 'copy'); if (info.video.codec === 'hevc') args.push('-tag:v', 'hvc1'); }
    else args.push(...this.encoder, '-vf', "scale='min(1920,iw)':-2,format=yuv420p", '-g', '96');
    if (a) args.push(...(copy && a.codec === 'aac' && a.channels <= 2 ? ['-c:a', 'copy'] : ['-c:a', 'aac', '-b:a', '192k', '-ac', '2', '-af', 'aresample=async=1000']));
    args.push('-sn', '-dn', '-map_metadata', '-1', '-map_chapters', '-1', '-max_muxing_queue_size', '4096', '-movflags', 'frag_keyframe+empty_moov+default_base_moof+delay_moov', '-frag_duration', '2000000', ...back, '-f', 'mp4', 'pipe:1');
    if (s) args.push('-map', `0:${s.index}`, '-c:s', 'webvtt', '-flush_packets', '1', ...back, '-f', 'webvtt', 'pipe:3');
    const p = spawn('ffmpeg', args, { windowsHide: true, stdio: ['ignore', 'pipe', 'pipe', s ? 'pipe' : 'ignore'] });
    let err = '';
    const ses = { cues: [], done: false, error: '', at: Date.now() };
    if (sid) { this.sessions.set(sid, ses); for (const [k, v] of this.sessions) if (Date.now() - v.at > 6 * 36e5) this.sessions.delete(k); }
    if (s) {
      let buf = ''; p.stdio[3].setEncoding('utf8');
      p.stdio[3].on('data', (d) => { buf += d.replace(/\r/g, ''); const parts = buf.split('\n\n'); buf = parts.pop(); for (const c of parts) { const q = cue(c); if (q) ses.cues.push(q); } });
      p.stdio[3].on('end', () => { const q = cue(buf); if (q) ses.cues.push(q); });
      p.stdio[3].on('error', () => {});
    }
    p.stderr.on('data', (d) => { err = (err + d).slice(-1500); });
    p.on('error', (e) => { ses.error = e.message; res.destroy(); });
    p.on('close', (c) => { ses.done = true; if (c) ses.error = err.trim().split('\n').at(-1); });
    res.writeHead(200, { 'Content-Type': 'video/mp4', 'Cache-Control': 'no-store', 'Accept-Ranges': 'none' });
    p.stdout.pipe(res);
    res.on('close', () => p.kill('SIGKILL'));
  }

  /** Only the subtitles inside a file, from a time on, for a player that gets the film another way. */
  words(url, info, sub, start, sid) {
    const s = info.subs[sub]; if (!s) return; const p = spawn('ffmpeg', ['-hide_banner', '-v', 'error', '-nostdin', '-readrate', '12', ...(start > 0 ? ['-ss', String(start)] : []), ...net(url), '-i', url, '-map', `0:${s.index}`, '-c:s', 'webvtt', '-flush_packets', '1', '-f', 'webvtt', 'pipe:1'], { windowsHide: true, stdio: ['ignore', 'pipe', 'ignore'] });
    const ses = { cues: [], done: false, error: '', at: Date.now(), asked: Date.now() }; this.sessions.set(sid, ses); let buf = ''; p.stdout.setEncoding('utf8');
    p.stdout.on('data', (d) => { buf += d.replace(/\r/g, ''); const l = buf.split('\n\n'); buf = l.pop(); for (const c of l) { const q = cue(c); if (q) ses.cues.push(q); } });
    const look = setInterval(() => { if (Date.now() - ses.asked > 20e3) p.kill('SIGKILL'); }, 5e3); p.on('error', () => {}); p.on('close', () => { clearInterval(look); const q = cue(buf); if (q) ses.cues.push(q); ses.done = true; });
  }

  // Pictures are made once, a few at a time, and kept on disk.
  // Posters never wait behind the slower video frames.
  async slot(kind, fn) {
    const l = this.lines[kind];
    if (l.busy >= l.max) await new Promise((r) => l.wait.push(r)); else l.busy++;
    try { return await fn(); } finally { const n = l.wait.shift(); if (n) n(); else l.busy--; }
  }
  async picture(kind, name, make) {
    const file = path.join(this.thumbs, name + '.jpg');
    try { await fs.access(file); return file; } catch {}
    if (!this.making.has(name)) this.making.set(name, this.slot(kind, async () => { const buf = await make(); if (buf.length < 500) throw new Error('no picture'); await fs.writeFile(file, buf); return file; }).finally(() => this.making.delete(name)));
    return this.making.get(name);
  }
  /** The nearest whole picture to a time, small and quick. */
  peek(url, t) { return this.slot('peek', () => run('ffmpeg', ['-v', 'error', '-skip_frame', 'nokey', '-ss', String(t), '-noaccurate_seek', ...net(url), '-i', url, '-an', '-sn', '-dn', '-frames:v', '1', '-vf', 'scale=240:-2,format=yuvj420p', '-q:v', '5', '-f', 'mjpeg', 'pipe:1'], { timeout: 9000 })); }
  poster(name, url, w) {
    return this.picture('poster', `${name}-${w}`, async () => {
      const input = await download(url);
      try { return await run('ffmpeg', ['-v', 'error', '-i', 'pipe:0', '-frames:v', '1', '-vf', `scale='min(${w},iw)':-2`, '-q:v', '4', '-f', 'mjpeg', 'pipe:1'], { timeout: 20000, input }); } catch (e) { e.broken = true; throw e; }
    });
  }
  frame(name, url, w) {
    return this.picture('frame', `${name}-f${w}`, async () => {
      const { duration } = await this.probe(url);
      return run('ffmpeg', ['-v', 'error', '-ss', String(Math.round((duration || 600) * 0.22)), ...net(url), '-i', url, '-vf', `thumbnail=60,scale=${w}:-2,format=yuvj420p`, '-frames:v', '1', '-q:v', '4', '-f', 'mjpeg', 'pipe:1'], { timeout: 40000 });
    });
  }
}

// The media servers sometimes leave a request hanging: give up early and ask again.
async function download(url) {
  for (let n = 1; ; n++) {
    try {
      const r = await fetch(url, { signal: AbortSignal.timeout(6000) });
      if (r.ok) return Buffer.from(await r.arrayBuffer());
      await r.body?.cancel(); const e = new Error(`picture: ${r.status}`); e.broken = r.status === 404 || r.status === 403; throw e;
    } catch (e) { if (e.broken || n === 3) throw e; await new Promise((r) => setTimeout(r, 400 * n)); }
  }
}

const secs = (t) => t.split(':').reduce((a, b) => a * 60 + parseFloat(b), 0);
function cue(block) {
  const l = block.split('\n'), n = l.findIndex((x) => x.includes('-->')); if (n < 0) return null;
  const m = l[n].match(/([\d:.]+)\s*-->\s*([\d:.]+)/), text = l.slice(n + 1).join('\n').trim();
  return m && text ? [secs(m[1]), secs(m[2]), text] : null;
}
export function parseSubs(buf) {
  let t = buf.toString('utf8'); if (t.includes('\ufffd')) t = new TextDecoder('windows-1252').decode(buf);
  t = t.replace(/^\ufeff/, '').replace(/\r/g, '');
  if (/^\[Script Info\]/im.test(t)) return t.split('\n').filter((x) => x.startsWith('Dialogue:')).map((x) => { const p = x.slice(9).split(','); return [secs(p[1]), secs(p[2]), p.slice(9).join(',').replace(/\{[^}]*\}/g, '').replace(/\\N/gi, '\n')]; });
  return t.replace(/(\d\d),(\d{3})/g, '$1.$2').split(/\n\s*\n/).map(cue).filter(Boolean);
}
