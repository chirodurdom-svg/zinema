// Films for iPhones and iPads. Their browsers cannot put a film together from pieces the page hands them; they want a list of
// short files, which they fetch by themselves. The list is written at once for the whole film, the files are made when asked for.
import { spawn } from 'node:child_process';
import fs from 'node:fs';
import path from 'node:path';
import { net } from './media.mjs';

const LONG = 6, AHEAD = 40, IDLE = 90e3, MOST = 4;
const wait = (ms) => new Promise((r) => setTimeout(r, ms));
/** Voices up, music and effects down, as the player does it elsewhere. */
const voice = (level) => { const k = level / 60; return `bass=g=${(-11 * k).toFixed(1)}:f=220,treble=g=${(-6 * k).toFixed(1)}:f=6500,equalizer=f=1800:t=q:w=0.6:g=${(6 * k).toFixed(1)},acompressor=threshold=-24dB:ratio=${(1 + 5 * k).toFixed(1)}:attack=10:release=250:makeup=${(1 + k).toFixed(1)}`; };

export class Hls {
  constructor(dir, media) { this.dir = dir; this.media = media; this.all = new Map(); fs.rmSync(dir, { recursive: true, force: true }); setInterval(() => this.tidy(), 15e3).unref(); }

  list(info) {
    const n = Math.max(1, Math.ceil(info.duration / LONG)), l = ['#EXTM3U', '#EXT-X-VERSION:3', `#EXT-X-TARGETDURATION:${LONG + 1}`, '#EXT-X-MEDIA-SEQUENCE:0', '#EXT-X-PLAYLIST-TYPE:VOD', '#EXT-X-INDEPENDENT-SEGMENTS'];
    for (let i = 0; i < n; i++) l.push(`#EXTINF:${Math.max(0.1, Math.min(LONG, info.duration - i * LONG)).toFixed(3)},`, i + '.ts');
    return l.join('\n') + '\n#EXT-X-ENDLIST\n';
  }

  stop(s) { s.run++; s.proc?.kill('SIGKILL'); s.proc = null; }
  drop(key) { const s = this.all.get(key); if (!s) return; this.all.delete(key); this.stop(s); setTimeout(() => fs.rm(s.dir, { recursive: true, force: true }, () => {}), 500); }
  tidy() { for (const [k, s] of this.all) { if (s.proc && Date.now() - s.at > IDLE) this.stop(s); if (Date.now() - s.at > 20 * IDLE) this.drop(k); } }

  /** Makes the files from number n on, as fast as needed: a little ahead of the viewer, not the whole film. */
  begin(s, n) {
    this.stop(s); const run = s.run, { info, audio, clean } = s, a = info.audio[audio], enc = this.media.encoder, t = n * LONG; s.from = n; s.error = '';
    const args = ['-hide_banner', '-v', 'error', '-nostdin', '-hwaccel', 'auto', '-readrate', '2', '-readrate_initial_burst', String(AHEAD)]; if (t) args.push('-ss', String(t));
    args.push(...net(s.url), '-i', s.url, '-map', `0:${info.video.index}`); if (a) args.push('-map', `0:${a.index}`);
    args.push(...enc, ...(/nvenc/.test(enc[1]) ? ['-forced-idr', '1'] : /qsv|amf/.test(enc[1]) ? ['-forced_idr', '1'] : []), '-vf', "scale='min(1920,iw)':-2,format=yuv420p", '-profile:v', 'high', '-force_key_frames', `expr:gte(t,n_forced*${LONG})`, '-maxrate', '12M', '-bufsize', '24M');
    if (a) args.push('-c:a', 'aac', '-b:a', '192k', '-ac', '2', '-ar', '48000', '-af', 'aresample=async=1000' + (clean ? ',' + voice(clean) : ''));
    args.push('-sn', '-dn', '-map_metadata', '-1', '-max_muxing_queue_size', '4096', '-output_ts_offset', String(t), '-muxdelay', '0', '-muxpreload', '0', '-f', 'hls', '-hls_time', String(LONG), '-hls_list_size', '0', '-start_number', String(n), '-hls_segment_type', 'mpegts', '-hls_flags', 'temp_file+independent_segments', '-hls_segment_filename', path.join(s.dir, '%d.ts'), path.join(s.dir, 'x.m3u8'));
    const p = s.proc = spawn('ffmpeg', args, { windowsHide: true, stdio: ['ignore', 'ignore', 'pipe'] }); let err = '';
    p.stderr.on('data', (d) => { err = (err + d).slice(-1000); }); p.on('error', (e) => { if (s.run === run) { s.error = e.message; s.proc = null; } });
    p.on('close', (c) => { if (s.run !== run) return; s.proc = null; if (c) s.error = err.trim().split('\n').at(-1) || 'stopped'; });
  }

  /** One short file, when it is ready. */
  async part(key, url, info, audio, clean, n, gone) {
    let s = this.all.get(key);
    if (!s) {
      for (const [k] of [...this.all].sort((a, b) => a[1].at - b[1].at).slice(0, Math.max(0, this.all.size - MOST + 1))) this.drop(k);
      s = { url, info, audio, clean, dir: path.join(this.dir, key.replace(/[^\w-]/g, '_')), proc: null, from: -1, run: 0, at: 0, error: '' }; fs.mkdirSync(s.dir, { recursive: true }); this.all.set(key, s);
    }
    s.at = Date.now(); const file = (i) => path.join(s.dir, i + '.ts'); if (fs.existsSync(file(n))) { this.forget(s, n); return file(n); }
    // Is it on its way? The newest file tells how far the work has come.
    let last = s.from - 1; while (fs.existsSync(file(last + 1))) last++;
    if (!s.proc || n < s.from || n > last + 3) this.begin(s, n);
    const run = s.run; for (let i = 0; i < 400; i++) { if (fs.existsSync(file(n))) { this.forget(s, n); return file(n); } if (gone() || s.run !== run) return null; if (!s.proc) { await wait(60); if (fs.existsSync(file(n))) return file(n); throw new Error(s.error || 'The end of the film'); } await wait(75); s.at = Date.now(); }
    throw new Error('The media server is too slow.');
  }
  /** What was watched a while ago goes. */
  forget(s, n) { for (let i = n - 12; i > n - 16 && i >= 0; i--) fs.unlink(path.join(s.dir, i + '.ts'), () => {}); }
}
