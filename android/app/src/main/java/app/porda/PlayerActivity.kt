package app.porda

import android.annotation.SuppressLint
import android.app.Activity
import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.graphics.drawable.Icon
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Rational
import android.view.GestureDetector
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.interfaces.IMedia
import org.videolan.libvlc.util.VLCVideoLayout
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** The video player. libVLC plays every file as it is on the server, so nothing has to be converted. */
class PlayerActivity : Activity() {
    companion object {
        private const val PIP = "app.zinema.PIP"
        fun stream(c: Context, title: String, file: String): Intent = Intent(c, PlayerActivity::class.java).putExtra("title", title).putExtra("file", file)
        fun saved(c: Context, file: String): Intent = Intent(c, PlayerActivity::class.java).putExtra("file", file).putExtra("saved", true)
        /** The screen sizes, in the order the button goes through them. */
        private val FITS = listOf(MediaPlayer.ScaleType.SURFACE_BEST_FIT to "Best fit", MediaPlayer.ScaleType.SURFACE_FIT_SCREEN to "Fit screen", MediaPlayer.ScaleType.SURFACE_FILL to "Fill",
            MediaPlayer.ScaleType.SURFACE_16_9 to "16:9", MediaPlayer.ScaleType.SURFACE_ORIGINAL to "Center")
        private const val LINE = 0xFF64B5FF.toInt()                 // the blue of the seek bar and of what is chosen
        private const val PANEL = 0xF0141920.toInt()
        private const val DIM = 0xFFB4B9C3.toInt()
        /** Loads the video engine while the title page is being read, so Play does not have to wait for it. */
        fun warm(app: App) { if (!warmed) { warmed = true; thread(name = "warm") { try { engine(app, options(app.settings)) } catch (e: Throwable) { } } } }
        @Volatile private var warmed = false
        private var engine: LibVLC? = null; private var engineWith = emptyList<String>()
        /** Making the engine is the slowest step of opening a film, so one is made beforehand and kept for the next film too; only other subtitle or sound settings need a new one. */
        @Synchronized private fun engine(c: Context, with: List<String>): LibVLC {
            engine?.let { if (engineWith == with) return it }
            val old = engine; engine = null; val v = LibVLC(c.applicationContext, ArrayList(with)); v.setUserAgent("FilmApp", "FilmApp"); engine = v; engineWith = with
            if (old != null) closer.execute { try { old.release() } catch (e: Throwable) { } }
            return v
        }
        private fun options(set: Settings): List<String> = listOf("--audio-time-stretch", "--no-stats", "--no-video-title-show", "--freetype-rel-fontsize=" + (1600 / set.int("subsize").coerceIn(50, 300))) + subtitleLook(set)
        /** How strong Clean voice is, from 10 to 100; 60 is what it was before there was a bar. */
        private fun strength(set: Settings) = set.int("voicelevel").coerceIn(10, 100)
        /** How much a tone is raised or lowered: speech up, rumble and hiss down. The engine takes no more than 20. */
        internal fun band(f: Float, level: Int): Float = ((if (f < 100) -12f else if (f < 250) -6f else if (f < 450) 1f else if (f < 4000) 5f else if (f < 7000) 0f else -6f) * level / 60f).coerceIn(-20f, 20f)
        private fun subtitleLook(set: Settings): List<String> {
            val back = set.int("subback"); val edge = set["subedge"]
            return listOf("--freetype-color=" + (set["subcolor"].toIntOrNull(16) ?: 0xFFFFFF), "--freetype-background-color=0", "--freetype-background-opacity=" + (if (back == 2) 255 else if (back == 1) 140 else 0),
                "--freetype-outline-thickness=" + (if (edge == "outline") 6 else if (edge == "shadow") 2 else 0), "--freetype-outline-opacity=" + (if (edge == "none") 0 else 255), "--freetype-shadow-opacity=" + (if (edge == "shadow") 200 else 0),
                "--sub-margin=" + listOf(0, 60, 140)[set.int("subpos").coerceIn(0, 2)])
        }
        /** Films in ten-bit colour are common among series. A video chip that does not know them shows wrong or negative colours, so on such phones the processor decodes them. */
        private val chip by lazy {
            val all = try { android.media.MediaCodecList(android.media.MediaCodecList.REGULAR_CODECS).codecInfos.filter { !it.isEncoder && (if (Build.VERSION.SDK_INT >= 29) it.isHardwareAccelerated else !it.name.startsWith("OMX.google.") && !it.name.startsWith("c2.android.")) } } catch (e: Exception) { emptyList() }
            fun knows(type: String, vararg deep: Int): Boolean { val l = all.filter { i -> i.supportedTypes.any { it.equals(type, true) } }; return l.isEmpty() || l.any { i -> try { i.getCapabilitiesForType(type).profileLevels.any { it.profile in deep } } catch (e: Exception) { true } } }
            Pair(knows("video/hevc", 2, 4096, 8192), knows("video/avc", 16))
        }
        /** @param profile as the file says it: 2 and above is ten bits or more for HEVC, 110 and above for H.264 */
        internal fun tooDeep(codec: String, profile: Int, hevcTen: Boolean, avcTen: Boolean): Boolean { val c = codec.lowercase(); return if (c.startsWith("hev") || c.startsWith("hvc") || c.contains("265")) !hevcTen && (profile == 2 || profile == 4) else (c.startsWith("h264") || c.startsWith("avc") || c.contains("264")) && !avcTen && profile in listOf(110, 122, 244) }
        /** Closing a stalled stream can take seconds, so it happens here, one after the other. */
        private val closer = java.util.concurrent.Executors.newSingleThreadExecutor()
    }
    /** The buttons of the notification reach the player through this. */
    object Remote { @Volatile var player: PlayerActivity? = null }
    private class Clip(val id: String, val title: String, val name: String, val label: String, val uri: Uri, val subs: List<Uri>, val res: Int = 0, val group: String = "")

    private val main = Handler(Looper.getMainLooper())
    private val set by lazy { app.settings }
    private val skip: Long get() = set.int("skip") * 1000L
    private val sound by lazy { getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    private var clips: List<Clip> = emptyList()
    private var at = 0
    private var soft = ""                                        // the video the processor decodes because the chip would show wrong colours
    private var player: MediaPlayer? = null
    private var time = 0L; private var length = 0L
    private var target = -1L; private var targetAt = 0L          // where a seek is heading
    private var tries = 0
    private var wantPlay = true
    private var slaves = false; private var touchedAudio = false; private var touchedSubs = false
    private var boost = 0                                         // percent above the full volume
    private var sleepAt = 0L; private var sleepAtEnd = false
    private var preview: Preview? = null; private lateinit var picture: android.widget.ImageView
    private var seenFile = ""                                    // the download that was just watched to the end
    private var delay = 0L; private var speed = 1f; private var fit = 0
    private var locked = false; private var shown = true; private var dragging = false
    private var savedAt = 0L; private var panel = ""; private var alive = true; private var noisy = false
    private var behind = false; private var floated = false      // sound only, screen away; was in the small window
    private var stopped = false
    private var held = false; private var swipe = -1L; private var fd: android.os.ParcelFileDescriptor? = null
    private var audioDelay = 0L
    private var muted = false
    private lateinit var muteButton: ImageButton
    private lateinit var listButton: ImageButton
    private lateinit var levelBar: LevelBar
    private var lift = 0   // how much higher the controls reach on a small phone
    private var tip: View? = null; private var tipped = false

    private lateinit var root: FrameLayout
    private lateinit var screen: VLCVideoLayout
    private lateinit var controls: FrameLayout
    private lateinit var heading: TextView
    private lateinit var subheading: TextView
    private lateinit var now: TextView
    private lateinit var total: TextView
    private lateinit var bar: SeekBar
    private lateinit var playButton: ImageButton
    private lateinit var nextButton: ImageButton
    private lateinit var prevButton: ImageButton
    private lateinit var spinner: ProgressBar
    private lateinit var still: android.widget.ImageView
    private lateinit var hint: TextView
    private lateinit var unlock: TextView
    private lateinit var menu: LinearLayout
    private lateinit var menuBox: ScrollView
    private lateinit var trouble: LinearLayout
    private lateinit var troubleText: TextView

    private fun dp(v: Int) = (v * resources.displayMetrics.density + 0.5f).toInt()
    private fun clock(ms: Long): String { val s = max(0, ms) / 1000; val h = s / 3600; return if (h > 0) "%d:%02d:%02d".format(h, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60) }

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (Build.VERSION.SDK_INT >= 28) window.attributes = window.attributes.apply { layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES }
        volumeControlStream = AudioManager.STREAM_MUSIC
        audioDelay = set.int("audiosync") * 1000L
        if (set.on("rotlock")) requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        set["bright"].toFloatOrNull()?.let { b -> window.attributes = window.attributes.apply { screenBrightness = b.coerceIn(0.01f, 1f) } }   // as it was left last time
        // One film at a time: a new one takes the place of the one still floating in the small window.
        Remote.player?.takeIf { it !== this }?.let { it.save(); it.finish() }
        Remote.player = this
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(pipKeys, IntentFilter(PIP), RECEIVER_NOT_EXPORTED) else @Suppress("UnspecifiedRegisterReceiverFlag") registerReceiver(pipKeys, IntentFilter(PIP))
        if (savedAt == 0L) app.health.mark("player")
        build(); setContentView(root); fullScreen()
        val again = saved?.getString("file")
        load(again ?: intent.getStringExtra("file") ?: "", saved?.getLong("time") ?: -1L)
    }
    override fun onSaveInstanceState(o: Bundle) { super.onSaveInstanceState(o); clips.getOrNull(at)?.let { o.putString("file", it.id); o.putLong("time", time) } }

    // ---- what to play
    private fun load(file: String, from: Long) {
        spinner.visibility = View.VISIBLE; trouble.visibility = View.GONE
        val title = intent.getStringExtra("title") ?: ""; val fromPhone = intent.getBooleanExtra("saved", false)
        thread {
            var message = "The media server did not answer. Is the phone on your home Wi-Fi?"; var start = file
            val l: List<Clip> = try {
                app.ready.await(60, TimeUnit.SECONDS)
                val d = app.downloads
                if (fromPhone) d.find(file)?.let { x -> d.ofTitle(x.title).map { Clip(it.id, it.title, it.name, it.label, d.places.uri(it.file), emptyList(), 0, it.part) } } ?: emptyList()
                else {
                    val t = app.library.detail(title)
                    if (t == null) { message = "This title is no longer on the server."; emptyList() }
                    else {
                        if (start.isEmpty()) start = app.store.lastFile(title).takeIf { f -> !app.store.isDone(title) && t.files.any { it.id == f } } ?: app.library.best(t)
                        t.files.map { f -> Clip(f.id, title, t.title, if (t.show || t.n > 1) Parse.full(f.group, f.label) else if (t.year > 0) t.year.toString() else "",
                            d.local(f.id) ?: Uri.parse(Servers.url(t.host, f.href)), f.subs.map { Uri.parse(Servers.url(t.host, it.href)) }, if (f.res > 0) f.res else if (t.files.size == 1) t.res else 0, f.group) }
                    }
                }
            } catch (e: Exception) { emptyList() }
            main.post {
                if (!alive) return@post
                if (l.isEmpty()) { fail(message); return@post }
                clips = l; at = max(0, l.indexOfFirst { it.id == start })
                app.store.played(l[at].title); app.library.played()
                begin(if (from >= 0) from else app.store.position(l[at].id) * 1000L)
            }
        }
    }

    /** A subtitle file the user added to this video, kept in the app. */
    private fun ownSub(id: String): File? = File(filesDir, "subs").listFiles()?.firstOrNull { it.nameWithoutExtension == id }
    private fun askSub() { try { @Suppress("DEPRECATION") startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), 31) } catch (e: Exception) { hint("This device cannot open files") } }
    @Deprecated("Deprecated in Java")
    override fun onActivityResult(code: Int, result: Int, data: Intent?) {
        @Suppress("DEPRECATION") super.onActivityResult(code, result, data)
        if (code == Gate.ASK) { app.gate.result(result == RESULT_OK); return }
        val u = data?.data; val c = clips.getOrNull(at); if (code != 31 || result != RESULT_OK || u == null || c == null) return
        thread {
            val ok = try {
                val name = contentResolver.query(u, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } ?: ""
                val ext = name.substringAfterLast('.', "").lowercase(); val b = contentResolver.openInputStream(u)!!.use { i -> val o = java.io.ByteArrayOutputStream(); val x = ByteArray(8192); while (o.size() < 5_000_000) { val n = i.read(x); if (n < 0) break; o.write(x, 0, n) }; o.toByteArray() }
                if (ext !in setOf("srt", "ass", "ssa", "vtt", "sub") || b.size >= 5_000_000 || b.isEmpty()) false
                else { val d = File(filesDir, "subs").also { it.mkdirs() }; ownSub(c.id)?.delete(); File(d, c.id + "." + ext).writeBytes(b); true }
            } catch (e: Exception) { false }
            main.post { if (alive) { if (ok) { hint("Subtitle added"); if (clips.getOrNull(at)?.id == c.id) begin(time) } else hint("Choose a .srt, .ass or .vtt file") } }
        }
    }

    private fun isShow(c: Clip) = intent.getBooleanExtra("saved", false) || app.library.state.byId[c.title]?.show == true
    private fun nextClip(): Clip? { val c = clips.getOrNull(at) ?: return null; return if (isShow(c)) clips.getOrNull(at + 1) else null }
    /** To the episode before or after this one, where it was left. */
    private fun go(by: Int) { if (at + by !in clips.indices) return; save(); at += by; tries = 0; begin(app.store.position(clips[at].id) * 1000L) }

    // ---- Smart download: while an episode from this phone is watched, the next one is fetched
    private val smart = Runnable { smartNext() }
    /** Time to think again: switched off within it, nothing is downloaded. */
    private val SMART_WAIT = 30_000L
    private fun smartSoon(ms: Long) { main.removeCallbacks(smart); main.postDelayed(smart, ms) }
    private fun smartNext() {
        val c = clips.getOrNull(at) ?: return; if (!app.store.smart(c.title) || !series(c)) return; if (player?.isPlaying != true) { smartSoon(5000); return }
        thread { val r = try { app.downloads.smart(c.title, c.id) } catch (e: Exception) { null }; main.post { if (alive && clips.getOrNull(at)?.id == c.id) { if (r == null) smartSoon(15_000) else if (r.isNotEmpty()) hint("Next episode is downloading") } } }
    }
    private fun series(c: Clip) = app.library.state.byId[c.title]?.show ?: c.group.isNotEmpty()
    /** The first time a series is played: a switch for its Smart download, for three and a half seconds. */
    private fun offerSmart() {
        val c = clips.getOrNull(at) ?: return; if (tipped || behind || locked || app.store.track(c.title, "m") != null || app.profiles.current.kids || !series(c)) return; tipped = true; app.store.track(c.title, "m", "0")
        val v = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; background = glass(0xD9161B24.toInt(), 24); setPadding(dp(6), dp(8), dp(6), dp(12)); isClickable = true }
        v.addView(switch("Smart download", false) { on -> app.store.track(c.title, "m", if (on) "1" else "0"); if (on) smartSoon(SMART_WAIT); main.removeCallbacks(clearTip); main.postDelayed(clearTip, 1600) })
        v.addView(text("While you watch this series, the next episode downloads by itself.", 13f, DIM).apply { setPadding(dp(16), 0, dp(16), 0) })
        tip = v; root.addView(v, at(dp(300), -2, Gravity.START or Gravity.BOTTOM).apply { leftMargin = dp(20); bottomMargin = dp(132 + lift) }); main.postDelayed(clearTip, 3500)
    }
    private val clearTip = Runnable { tip?.let { root.removeView(it) }; tip = null }

    /** The same video from the same second, after a choice the engine only takes at the start. */
    private fun reload() { val w = wantPlay; val from = time; val me = player; save(); freeze { if (alive && player === me) { begin(from); wantPlay = w } } }
    /** A copy of what the video surface shows lies over it while the engine starts again: no black, and no jump in size. */
    private fun freeze(then: () -> Unit) {
        val s = surface(screen)
        if (Build.VERSION.SDK_INT < 24 || behind || still.visibility == View.VISIBLE || s == null || s.width <= 0 || s.height <= 0 || !s.holder.surface.isValid) return then()
        try {
            val b = android.graphics.Bitmap.createBitmap(s.width, s.height, android.graphics.Bitmap.Config.ARGB_8888)
            android.view.PixelCopy.request(s, b, { r ->
                if (r == android.view.PixelCopy.SUCCESS && alive) {
                    val a = IntArray(2); val o = IntArray(2); s.getLocationInWindow(a); root.getLocationInWindow(o)
                    // The copy covers the whole screen, black around the picture: the engine starts in a surface of another size.
                    val whole = android.graphics.Bitmap.createBitmap(root.width, root.height, android.graphics.Bitmap.Config.ARGB_8888)
                    android.graphics.Canvas(whole).apply { drawColor(Color.BLACK); drawBitmap(b, (a[0] - o[0]).toFloat(), (a[1] - o[1]).toFloat(), null) }
                    still.setImageBitmap(whole); thawing = false; still.visibility = View.VISIBLE
                    main.removeCallbacks(thaw); main.postDelayed(thaw, 8000)
                }
                then()
            }, main)
        } catch (e: Exception) { then() } catch (e: OutOfMemoryError) { then() }
    }
    private fun surface(v: View): android.view.SurfaceView? = v as? android.view.SurfaceView ?: (v as? android.view.ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { surface(g.getChildAt(it)) } }
    private var thawing = false
    private val thaw = Runnable { thawing = false; still.visibility = View.GONE; still.setImageDrawable(null) }
    /** The ring only shows for a wait that can be felt. */
    private var ringDue = false
    private val showRing = Runnable { ringDue = false; spinner.visibility = View.VISIBLE }
    private fun ring(on: Boolean) { if (!on) { ringDue = false; main.removeCallbacks(showRing); spinner.visibility = View.GONE } else if (spinner.visibility != View.VISIBLE && !ringDue) { ringDue = true; main.postDelayed(showRing, 350) } }
    private fun begin(from: Long) {
        val c = clips.getOrNull(at) ?: return
        smartSoon(SMART_WAIT); app.downloads.opened(c.id); sweep(); close(); time = max(0, from); length = 0; target = -1; slaves = false; touchedAudio = false; touchedSubs = false; wantPlay = true
        heading.text = c.name; about(c, c.res)
        val series = clips.size > 1 && (nextClip() != null || at > 0 && isShow(c))
        for ((b, on) in listOf(prevButton to (at > 0), nextButton to (nextClip() != null))) { b.visibility = if (series) View.VISIBLE else View.GONE; b.isEnabled = on; b.isFocusable = on; b.alpha = if (on) 1f else 0.35f }
        listButton.visibility = if (clips.size > 1 && set.on("blist")) View.VISIBLE else View.GONE
        if (still.visibility == View.VISIBLE) ring(true) else spinner.visibility = View.VISIBLE
        trouble.visibility = View.GONE; startedAt = time; sparse = false; filling = false; main.removeCallbacks(landed)
        // A second restart while the old picture is still up: it stays until this one moves.
        thawing = false; if (still.visibility == View.VISIBLE) { main.removeCallbacks(thaw); main.postDelayed(thaw, 8000) }
        try {
            val v = engine(this, options(set))
            val p = MediaPlayer(v); player = p
            voices(p)
            if (!behind) { p.attachViews(screen, null, true, false); p.videoScale = FITS[fit].first }
            p.setEventListener { e -> if (alive && player === p) event(p, e) }
            // A file in a folder of the user's own is only reachable through an open handle.
            val m = if (c.uri.scheme == "content") Media(v, contentResolver.openFileDescriptor(c.uri, "r")!!.also { fd = it }.fileDescriptor) else Media(v, c.uri)
            val chip = soft != c.id && app.store.track(c.title, "d") != "soft"; m.setHWDecoderEnabled(chip, false); if (behind) m.addOption(":no-video")
            for (o in listOf(":network-caching=700", ":file-caching=300", ":http-reconnect", ":no-sub-autodetect-file", ":no-mkv-preload-local-dir")) m.addOption(o)
            if (time > 5000) m.addOption(":start-time=" + "%.3f".format(java.util.Locale.US, time / 1000.0))
            p.media = m; m.release()
            @Suppress("DEPRECATION") sound.requestAudioFocus(focus, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN)
            p.play()
            if (speed != 1f) p.rate = speed
            if (delay != 0L) p.setSpuDelay(delay)
            if (audioDelay != 0L) p.setAudioDelay(audioDelay)
        } catch (e: Throwable) { fail("The video engine did not start: ${e.message}") }
        wake()
    }

    /** Voices stay, music and explosions go down: loud moments are held back, and the range of speech is lifted above the rest. */
    private fun voices(p: MediaPlayer) {
        // The equalizer stays in for the whole film, flat while Clean voice is off: putting it in or taking it out restarts
        // the sound, changing its bands does not. Flat is 12.04 before the bands in this engine: that leaves the loudness as it was.
        try {
            val on = set.on("nightsound"); val e = MediaPlayer.Equalizer.create(); val level = strength(set); e.preAmp = if (on) 8f else 12.04f
            for (i in 0 until MediaPlayer.Equalizer.getBandCount()) e.setAmp(i, if (on) band(MediaPlayer.Equalizer.getBandFrequency(i), level) else 0f)
            p.setEqualizer(e)
        } catch (x: Exception) { }
    }

    /** Under the name: the year or the episode, and how sharp the picture is. */
    private fun about(c: Clip, res: Int) { val q = if (res >= 2000) "4K" else if (res > 0) "${res}p" else ""; subheading.text = listOf(c.label, q).filter { it.isNotEmpty() }.joinToString("  ·  "); subheading.visibility = if (subheading.text.isEmpty()) View.GONE else View.VISIBLE }
    /** For files whose name does not say it, the picture itself is measured; wide films are lower than their class. */
    private fun measure() { val c = clips.getOrNull(at) ?: return; if (c.res > 0) return; val v = try { player?.currentVideoTrack } catch (e: Exception) { null } ?: return; val h = max(v.height, v.width * 9 / 16); about(c, listOf(2160, 1080, 720, 576, 480, 360, 240).firstOrNull { h >= it * 0.93 } ?: 0) }

    /** Starts again without the video chip when this film is one it cannot show. */
    private fun colours(): Boolean {
        val c = clips.getOrNull(at) ?: return false; if (behind || soft == c.id || app.store.track(c.title, "d") == "soft") return false
        val t = try { player?.currentVideoTrack } catch (e: Exception) { null } ?: return false
        if (!tooDeep(t.originalCodec ?: t.codec ?: "", t.profile, chip.first, chip.second)) return false
        soft = c.id; app.health.mark("ten bits, without the chip"); reload(); return true
    }

    /** Takes the player apart without making the screen wait for the network. */
    private fun close() {
        preview?.close(); preview = null; if (::picture.isInitialized) picture.visibility = View.GONE
        val p = player; val f = fd; player = null; fd = null
        main.removeCallbacks(tracks)
        if (p == null) { f?.close(); return }
        p.setEventListener(null)
        try { p.detachViews() } catch (e: Exception) { }
        closer.execute { try { p.stop(); p.release() } catch (e: Throwable) { }; try { f?.close() } catch (e: java.io.IOException) { } }
    }

    private fun event(p: MediaPlayer, e: MediaPlayer.Event) {
        when (e.type) {
            MediaPlayer.Event.Buffering -> { filling = e.buffering < 100f; if (filling && wantPlay) ring(true) else ring(false) }
            MediaPlayer.Event.Playing -> { showPlaying(); offerSmart(); if (!slaves) { slaves = true; clips.getOrNull(at)?.let { c -> c.subs.forEach { s -> p.addSlave(IMedia.Slave.Type.Subtitle, s, false) }; ownSub(c.id)?.let { f -> touchedSubs = true; p.addSlave(IMedia.Slave.Type.Subtitle, Uri.fromFile(f), true) } } }; soonTracks(); if (muted || boost > 0) loud(); voices(p); if (audioDelay != 0L) p.setAudioDelay(audioDelay); if (!wantPlay) p.pause(); if (behind) SoundService.show(this) }
            MediaPlayer.Event.Paused -> { showPlaying(); save(); if (behind) SoundService.show(this) }
            MediaPlayer.Event.ESAdded -> soonTracks()
            MediaPlayer.Event.Vout -> if (e.voutCount > 0 && !colours()) { measure(); refit(); main.postDelayed({ if (alive && player === p) refit() }, 400); if (still.visibility == View.VISIBLE) { main.removeCallbacks(thaw); main.postDelayed(thaw, 1500) } }
            MediaPlayer.Event.LengthChanged -> if (e.lengthChanged > 0) length = e.lengthChanged
            MediaPlayer.Event.TimeChanged -> {
                val t = e.timeChanged
                // Right after a seek the old position is still reported for a moment.
                if (target >= 0) { val since = System.currentTimeMillis() - targetAt; if (since > 6000 || (since > 700 && abs(t - target) < 12_000)) target = -1 else return }
                if (t > 0) { time = t; if (t > 3000) ring(false) }
                if (still.visibility == View.VISIBLE && !thawing && t > startedAt + 150) { thawing = true; main.removeCallbacks(thaw); main.postDelayed(thaw, 450); ring(false) }
                if (System.currentTimeMillis() - savedAt > 8000) { save(); if (savedAt != 0L) tries = 0 }
                if (shown && !dragging) paint()
            }
            MediaPlayer.Event.EncounteredError -> again("This video would not play. The file may be damaged, or the media server did not answer.")
            MediaPlayer.Event.EndReached -> {
                if (length > 0 && time < length - max(20_000L, length / 50)) { again("The media server stopped sending this file."); return }
                if (length > 0) time = length
                save(); seenToEnd()
                if (sleepAtEnd) { sleepAtEnd = false; finish(); return }
                if (nextClip() != null && set.on("autonext")) { at++; begin(0) } else finish()
            }
        }
    }

    /** The stream broke off: go on from the same place, a few times, before giving up. */
    private fun again(message: String) {
        if (++tries > 4) { close(); fail(message); return }
        val t = time; val me = player; spinner.visibility = View.VISIBLE
        main.postDelayed({ if (alive && player === me && clips.isNotEmpty()) begin(t) }, 700L * tries)
    }
    private fun fail(message: String) { ring(false); thaw.run(); if (locked) lock(false); troubleText.text = message; trouble.visibility = View.VISIBLE; trouble.getChildAt(1).requestFocus() }

    private fun seenToEnd() { val c = clips.getOrNull(at) ?: return; seenFile = c.id; app.downloads.watched(c.id) }
    /** Watched downloads go once the player has let go of them. */
    private fun sweep() { if (seenFile.isEmpty()) return; seenFile = ""; val d = app.downloads; main.post { closer.execute { d.expire() } } }
    private fun save() { val c = clips.getOrNull(at) ?: return; savedAt = System.currentTimeMillis(); app.store.save(c.title, c.id, nextClip()?.id, (time / 1000).toInt(), (length / 1000).toInt()) }

    // ---- audio and subtitles: the last choice is remembered for the next film
    private val tracks = Runnable { applyTracks() }
    private fun soonTracks() { main.removeCallbacks(tracks); main.postDelayed(tracks, 250) }
    private fun language(name: String): String = Regex("\\[([^\\]]+)\\]\\s*$").find(name)?.groupValues?.get(1)?.trim() ?: name.trim()
    private fun real(l: Array<MediaPlayer.TrackDescription>?) = l?.filter { it.id >= 0 } ?: emptyList()
    private fun applyTracks() {
        val p = player ?: return
        val title = clips.getOrNull(at)?.title ?: return
        if (!touchedAudio) { val w = app.store.track(title, "a") ?: set["audio"]; if (w.isNotEmpty()) real(p.audioTracks).let { l -> l.firstOrNull { language(it.name) == w } ?: l.firstOrNull { it.name.contains(w, true) } }?.let { if (p.audioTrack != it.id) p.setAudioTrack(it.id) } }
        if (!touchedSubs) { val w = app.store.track(title, "s") ?: if (set.on("suboff")) "" else set["subs"]; val t = if (w.isEmpty()) null else real(p.spuTracks).firstOrNull { language(it.name) == w }; val id = t?.id ?: -1; if (p.spuTrack != id) p.setSpuTrack(id) }
        if (panel.isNotEmpty()) drawMenu()
    }

    private fun remember(kind: String, name: String) { clips.getOrNull(at)?.let { app.store.track(it.title, kind, name) } }

    // ---- actions
    private fun toggle() { val p = player ?: return; if (p.isPlaying) { wantPlay = false; p.pause() } else { wantPlay = true; p.play() }; wake() }
    /** A skip goes to the nearest whole picture: that is quick. Where a film has too few of those for a skip forward to get
     *  anywhere, it is noticed once, and from then on that film lands on the exact second going forward. */
    private var sparse = false; private var skipFrom = 0L; private var skipTo = 0L
    private var filling = false
    private val landed: Runnable = Runnable { checkLanding() }
    private fun checkLanding() {
        val p = player ?: return
        // While the stream is still filling nothing can be said yet: on a slow network that would ask for the same place twice.
        if (filling) { main.postDelayed(landed, 800); return }
        if (wantPlay && time < skipFrom + 2000) { sparse = true; target = skipTo; targetAt = System.currentTimeMillis(); p.setTime(skipTo, false) }
    }
    private fun jump(by: Long, quiet: Boolean = false) {
        val from = if (target >= 0) target else time
        seek(from + by, quiet, by > 0 && sparse)
        if (by > 0 && !sparse) { skipFrom = from; skipTo = from + by; main.postDelayed(landed, 1500) }
    }
    private var skipSum = 0L; private var skipAt = 0L
    /** Taps that follow each other are counted together: +10, +20, +30. */
    private fun skipHint(by: Long) {
        val now = System.currentTimeMillis(); if (now - skipAt > 900 || (skipSum < 0) != (by < 0)) skipSum = 0
        skipSum += by; skipAt = now; hint("${if (by < 0) "−" else "+"}${abs(skipSum) / 1000} seconds")
    }
    /** @param exact lands on the very second; without it on the nearest whole picture, which is quicker
     *  @param quiet from a gesture: the film moves, the controls stay away unless they are there already */
    private fun seek(to: Long, quiet: Boolean = false, exact: Boolean = false) {
        val p = player ?: return; val t = max(0L, if (length > 0) min(to, length - 2000) else to)
        main.removeCallbacks(landed)
        target = t; targetAt = System.currentTimeMillis(); time = t
        p.setTime(t, !exact)
        paint(); if (!quiet || shown) wake()
    }
    private fun lock(on: Boolean) { locked = on; panel = ""; menuBox.visibility = View.GONE; if (on) hint("Controls locked"); wake() }
    private fun loud() { player?.volume = if (muted) 0 else 100 + boost }
    /** Only this film goes silent; the volume of the phone stays as it is. */
    private fun mute(on: Boolean) { muted = on; loud(); muteButton.setImageResource(if (on) R.drawable.muted else R.drawable.speaker); muteButton.contentDescription = if (on) "Sound on" else "Mute"; hint(if (on) "Muted" else "Sound on") }
    /** The engine works the size out from the picture, so it has to be told again once there is one. */
    private fun refit() { if (!behind) try { player?.videoScale = FITS[fit].first } catch (e: Exception) { } }
    /** Until the player is closed; the next film starts with the best fit again. */
    private fun resize(to: Int) { fit = to; player?.videoScale = FITS[to].first; hint(FITS[to].second) }
    private fun enterPip() {
        if (Build.VERSION.SDK_INT < 26) return
        try { enterPictureInPictureMode(pipParams()) } catch (e: Exception) { hint("Picture in picture is switched off on this phone") }
    }

    /** The shape of the film, and back, play or pause, forward: Android shows them on a tap of the small window and hides them again. It adds the cross and the way back itself. */
    @androidx.annotation.RequiresApi(26) private fun pipParams(): PictureInPictureParams {
        val v = player?.currentVideoTrack; val r = if (v != null && v.width > 0 && v.height > 0) Rational((v.width * 100L / v.height).toInt().coerceIn(50, 230), 100) else Rational(16, 9)
        fun key(n: Int, icon: Int, name: String) = RemoteAction(Icon.createWithResource(this, icon), name, name,
            PendingIntent.getBroadcast(this, n, Intent(PIP).setPackage(packageName).putExtra("key", n), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
        val step = set.int("skip"); val on = player?.isPlaying == true
        val all = listOf(key(1, R.drawable.turn_back, "Back $step seconds"), key(2, if (on) R.drawable.pause else R.drawable.play, if (on) "Pause" else "Play"), key(3, R.drawable.turn_forward, "Forward $step seconds"))
        return PictureInPictureParams.Builder().setAspectRatio(r).setActions(all.take(maxNumPictureInPictureActions)).build()
    }
    private val pipKeys = object : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) { when (i.getIntExtra("key", 0)) { 1 -> jump(-skip, true); 2 -> toggle(); 3 -> jump(skip, true) } } }

    // ---- the picture on screen
    private fun box(color: Int, radius: Int = 8) = GradientDrawable().apply { setColor(color); cornerRadius = dp(radius).toFloat() }
    private fun touch(): RippleDrawable { val f = StateListDrawable().apply { addState(intArrayOf(android.R.attr.state_focused), box(0x55FFFFFF, 24)); addState(intArrayOf(), box(0, 24)) }; return RippleDrawable(ColorStateList.valueOf(0x44FFFFFF), f, box(Color.WHITE, 24)) }
    private fun icon(id: Int, name: String, size: Int = 48, act: () -> Unit) = ImageButton(this).apply {
        setImageResource(id); contentDescription = name; background = touch(); scaleType = android.widget.ImageView.ScaleType.FIT_CENTER; val p = dp(if (size > 60) 10 else 11); setPadding(p, p, p, p)
        layoutParams = LinearLayout.LayoutParams(dp(size), dp(size)); setOnClickListener { act(); wake() }
    }
    /** Some seconds back or on: an arrow that turns that way, with the number inside. */
    private fun turn(id: Int, n: Int, name: String, act: () -> Unit) = FrameLayout(this).apply {
        addView(icon(id, name, 56, act).apply { val p = dp(8); setPadding(p, p, p, p) }, at(dp(56), dp(56), Gravity.CENTER))
        addView(text("$n", 11f, bold = true).apply { translationY = dp(2).toFloat(); importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }, at(-2, -2, Gravity.CENTER))
    }

    // ---- the volume, with a bar of its own at the right edge
    private fun loudest() = if (set.on("boost")) 1.5f else 1f
    /** @param v 1 is the full volume of the phone; what lies above makes the film itself louder */
    private fun volume(v: Float) {
        val m = sound.getStreamMaxVolume(AudioManager.STREAM_MUSIC); try { sound.setStreamVolume(AudioManager.STREAM_MUSIC, (min(1f, v) * m + 0.5f).toInt(), 0) } catch (e: SecurityException) { }
        val b = max(0, (v * 100).roundToInt() - 100); if (b != boost) { boost = b; loud() }; levelBar.show(v, loudest())
    }
    private fun louder(by: Int) {
        val m = sound.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1); if (muted && by > 0) mute(false)
        volume((sound.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / m + boost / 100f + by.toFloat() / min(m, 20)).coerceIn(0f, loudest()))
    }
    private inner class LevelBar(c: Context) : View(c) {
        private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG); private var value = 0f; private var top = 1f; private val gone = Runnable { visibility = GONE }
        private val sign = resources.getDrawable(R.drawable.speaker, null).mutate(); private val r = android.graphics.RectF()
        init { background = glass(0xB3161B24.toInt(), 27); importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }
        fun show(v: Float, most: Float) { value = v; top = most; visibility = VISIBLE; invalidate(); main.removeCallbacks(gone); main.postDelayed(gone, 1300) }
        override fun onDraw(c: android.graphics.Canvas) {
            val x = width / 2f; val a = dp(42).toFloat(); val z = height - dp(46).toFloat(); val w = dp(4).toFloat(); fun part(from: Float, to: Float, color: Int) { paint.color = color; r.set(x - w, from, x + w, to); c.drawRoundRect(r, w, w, paint) }
            paint.color = Color.WHITE; paint.textSize = 13 * resources.displayMetrics.scaledDensity; paint.textAlign = android.graphics.Paint.Align.CENTER; paint.typeface = Typeface.DEFAULT_BOLD; c.drawText("${(value * 100).roundToInt()}%", x, dp(28).toFloat(), paint)
            part(a, z, 0x40FFFFFF); if (value > 0.005f) part(z - (z - a) * min(1f, value / top), z, if (value > 1.005f) 0xFFFF9F43.toInt() else LINE)
            if (top > 1f) { paint.color = Color.WHITE; val y = z - (z - a) / top; c.drawRect(x - w, y - dp(1), x + w, y + dp(1), paint) }
            val s = dp(12); sign.setBounds(x.toInt() - s, height - dp(36), x.toInt() + s, height - dp(36) + 2 * s); sign.draw(c)
        }
    }
    private fun text(s: String, sp: Float, color: Int = Color.WHITE, bold: Boolean = false) = TextView(this).apply { text = s; textSize = sp; setTextColor(color); if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) }
    private fun button(s: String, act: () -> Unit) = text(s, 16f, bold = true).apply { background = touch(); gravity = Gravity.CENTER; setPadding(dp(16), dp(12), dp(16), dp(12)); isFocusable = true; isClickable = true; setOnClickListener { act(); wake() } }
    /** Looks like glass: a light tint with a bright rim. Real blur is not possible over a film. */
    private fun glass(color: Int = 0x33161B24, radius: Int = 26) = if (app.old) box(androidx.core.graphics.ColorUtils.compositeColors(color, 0xFF1B2130.toInt()), radius) else box(color, radius).apply { setStroke(max(1, dp(1)), 0x38FFFFFF) }
    /** Buttons that belong together, in one pill. */
    private fun pill() = row().apply { background = glass(0x59161B24); setPadding(dp(4), 0, dp(4), 0) }
    private fun row() = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    private fun at(w: Int, h: Int, g: Int) = FrameLayout.LayoutParams(w, h, g)

    @SuppressLint("ClickableViewAccessibility")
    private fun build() {
        root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        screen = VLCVideoLayout(this); root.addView(screen, at(-1, -1, Gravity.CENTER))
        still = android.widget.ImageView(this).apply { scaleType = android.widget.ImageView.ScaleType.FIT_XY; visibility = View.GONE; importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }; root.addView(still, at(-1, -1, Gravity.TOP or Gravity.START))
        val catcher = View(this).apply { isFocusable = false }; root.addView(catcher, at(-1, -1, Gravity.CENTER))

        controls = FrameLayout(this).apply { background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xB8000000.toInt(), 0x30000000, 0xCC000000.toInt())) }
        val top = row().apply { setPadding(dp(16), dp(12), dp(16), 0) }
        top.addView(pill().apply { setPadding(0, 0, 0, 0); addView(icon(R.drawable.back, "Back") { finish() }) }); val extra = pill()
        val names = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), 0, dp(12), 0) }
        heading = text("", 18f, bold = true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }; subheading = text("", 13f, DIM).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
        names.addView(heading); names.addView(subheading); top.addView(names, LinearLayout.LayoutParams(0, -2, 1f))
        // Along the top only the way back, the name and the three dots.
        extra.addView(icon(R.drawable.dots, "Speed, Clean voice and audio sync") { open("more") })
        top.addView(extra)
        controls.addView(top, at(-1, -2, Gravity.TOP))

        val low = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), 0, dp(20), dp(10)) }
        val line = row(); now = text("0:00", 13f); total = text("0:00", 13f, DIM)
        bar = SeekBar(this).apply { max = 1000; progressTintList = ColorStateList.valueOf(LINE); thumbTintList = ColorStateList.valueOf(LINE); progressBackgroundTintList = ColorStateList.valueOf(0x88FFFFFF.toInt()); contentDescription = "Position"; setPadding(dp(14), dp(10), dp(14), dp(10)); keyProgressIncrement = 5 }
        bar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(b: SeekBar, v: Int, user: Boolean) { if (!user || length <= 0) return; val t = length * v / 1000; if (dragging) { now.text = clock(t); peek(b, t); scrub(t); wake() } else seek(t) }
            override fun onStartTrackingTouch(b: SeekBar) { dragging = true; grabbed = time; wake() }
            override fun onStopTrackingTouch(b: SeekBar) { dragging = false; picture.visibility = View.GONE; main.removeCallbacks(clearHint); main.postDelayed(clearHint, 700); if (length > 0) seek(length * b.progress / 1000) }
        })
        line.addView(now); line.addView(bar, LinearLayout.LayoutParams(0, -2, 1f)); line.addView(total); low.addView(line)
        // Along the bottom everything else: the film on the left, some seconds and the lock in the middle, the tools on the right.
        val left = pill(); val mid = pill(); val right = pill(); val step = set.int("skip")
        prevButton = icon(R.drawable.prev, "Previous episode") { go(-1) }; left.addView(prevButton)
        playButton = icon(R.drawable.pause, "Play or pause", 52) { toggle() }; playButton.background = RippleDrawable(ColorStateList.valueOf(0x44FFFFFF), StateListDrawable().apply { addState(intArrayOf(android.R.attr.state_focused), glass(0x80FFFFFF.toInt(), 32)); addState(intArrayOf(), glass(0x40FFFFFF, 32)) }, box(Color.WHITE, 32)); left.addView(playButton, LinearLayout.LayoutParams(dp(52), dp(52)).apply { leftMargin = dp(6); rightMargin = dp(6) })
        nextButton = icon(R.drawable.next, "Next episode") { go(1) }; left.addView(nextButton)
        if (set.on("bskip")) mid.addView(turn(R.drawable.turn_back, step, "Back $step seconds") { jump(-skip) })
        if (!app.isTv) mid.addView(icon(R.drawable.lock_open, "Lock the controls") { lock(true) })
        if (set.on("bskip")) mid.addView(turn(R.drawable.turn_on, step, "Forward $step seconds") { jump(skip) })
        muteButton = icon(R.drawable.speaker, "Mute") { mute(!muted) }; if (set.on("bmute")) right.addView(muteButton)
        if (set.on("baudio")) right.addView(icon(R.drawable.sound, "Audio language") { open("audio") })
        if (set.on("bsubs")) right.addView(icon(R.drawable.subs, "Subtitles") { open("subs") })
        if (set.on("bsleep")) right.addView(icon(R.drawable.moon, "Sleep timer") { open("sleep") })
        listButton = icon(R.drawable.episodes, "Episodes") { open("eps") }; right.addView(listButton)
        if (Build.VERSION.SDK_INT >= 26 && packageManager.hasSystemFeature("android.software.picture_in_picture") && !app.isTv && set.on("bpip")) right.addView(icon(R.drawable.pip, "Picture in picture") { enterPip() })
        right.addView(icon(R.drawable.fit, "Screen size") { resize((fit + 1) % FITS.size) })
        for (x in listOf(left, mid)) if (x.childCount == 0) x.visibility = View.GONE
        // How they stand depends on the room there really is, so it is measured, and again whenever it changes.
        val tools = Tools(this, left, mid, right) { up -> val now = if (up > 0) (up / resources.displayMetrics.density).toInt() else 0; if (now != lift) { lift = now; main.post { (picture.layoutParams as FrameLayout.LayoutParams).bottomMargin = dp(124 + lift); picture.requestLayout() } } }
        low.addView(tools, LinearLayout.LayoutParams(-1, -2)); controls.addView(low, at(-1, -2, Gravity.BOTTOM)); root.addView(controls, at(-1, -1, Gravity.CENTER))

        picture = android.widget.ImageView(this).apply { scaleType = android.widget.ImageView.ScaleType.CENTER_CROP; background = glass(PANEL, 12); setPadding(dp(2), dp(2), dp(2), dp(2)); visibility = View.GONE }; root.addView(picture, at(dp(176), dp(99), Gravity.BOTTOM or Gravity.START).apply { bottomMargin = dp(124 + lift) })
        spinner = ProgressBar(this).apply { indeterminateTintList = ColorStateList.valueOf(LINE); isClickable = false }; root.addView(spinner, at(dp(96), dp(96), Gravity.CENTER))
        // Read over any picture: nearly black, a bright rim, and below the name so that the two never lie on each other.
        hint = text("", 20f, bold = true).apply { background = box(0xF205070B.toInt(), 26).apply { setStroke(dp(1), 0x80FFFFFF.toInt()) }; setPadding(dp(22), dp(11), dp(22), dp(11)); visibility = View.GONE }; root.addView(hint, at(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = dp(84) })
        levelBar = LevelBar(this).apply { visibility = View.GONE }; root.addView(levelBar, at(dp(54), dp(230), Gravity.END or Gravity.CENTER_VERTICAL).apply { rightMargin = dp(28) })
        unlock = button("Unlock") { lock(false) }.apply { background = glass(0xCC161B24.toInt(), 24); visibility = View.GONE; setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.lock, 0, 0, 0); compoundDrawablePadding = dp(10); compoundDrawableTintList = ColorStateList.valueOf(LINE) }
        root.addView(unlock, at(-2, -2, Gravity.BOTTOM or Gravity.START).apply { leftMargin = dp(20); bottomMargin = dp(16) })

        menu = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(8), dp(8), dp(8), dp(12)) }
        menuBox = ScrollView(this).apply { background = glass(0xEB161B24.toInt(), 26); clipToOutline = true; isVerticalScrollBarEnabled = false; addView(menu); visibility = View.GONE; isClickable = true }; root.addView(menuBox, at(dp(336), -1, Gravity.END).apply { setMargins(dp(12), dp(12), dp(12), dp(12)) })
        trouble = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setBackgroundColor(0xE6000000.toInt()); visibility = View.GONE; isClickable = true; setPadding(dp(40), 0, dp(40), 0) }
        troubleText = text("", 17f).apply { gravity = Gravity.CENTER; setPadding(0, 0, 0, dp(16)) }; trouble.addView(troubleText)
        trouble.addView(button("Try again") { tries = 0; if (clips.isEmpty()) load(intent.getStringExtra("file") ?: "", -1) else begin(time) }, LinearLayout.LayoutParams(-2, -2)); trouble.addView(button("Go back") { finish() }, LinearLayout.LayoutParams(-2, -2))
        root.addView(trouble, at(-1, -1, Gravity.CENTER))

        val g = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            private var kind = 0; private var from = 0f
            override fun onDown(e: MotionEvent): Boolean { kind = 0; return true }
            override fun onSingleTapConfirmed(e: MotionEvent): Boolean { if (panel.isNotEmpty()) closeMenu() else if (shown) hide() else wake(); return true }
            override fun onDoubleTap(e: MotionEvent): Boolean {
                if (locked) return true
                val x = e.x / root.width; val tap = set.on("gtap")
                if (tap && x < 0.35f) { jump(-skip, true); skipHint(-skip) } else if (tap && x > 0.65f) { jump(skip, true); skipHint(skip) } else toggle()
                return true
            }
            override fun onLongPress(e: MotionEvent) {
                val p = player ?: return; if (locked || e.pointerCount > 1 || !set.on("ghold") || !p.isPlaying) return
                held = true; p.rate = set.float("holdspeed"); hint.text = "${set["holdspeed"]}× speed"; hint.visibility = View.VISIBLE; main.removeCallbacks(clearHint); if (shown) hide()
            }
            override fun onScroll(a: MotionEvent?, b: MotionEvent, dx: Float, dy: Float): Boolean {
                if (locked || a == null || b.pointerCount > 1 || held || a.y < dp(40) || a.y > root.height - dp(24)) return true
                val moved = (a.y - b.y) / root.height
                if (kind == 0) {
                    if (abs(b.x - a.x) > abs(b.y - a.y)) kind = if (set.on("gseek") && length > 0) 3 else 4
                    else kind = if (a.x < root.width / 2f) (if (set.on("gbright")) 1 else 4) else if (set.on("gvolume")) 2 else 4
                    if (kind > 2) from = time.toFloat()
                    else from = if (kind == 1) window.attributes.screenBrightness.let { if (it < 0) 0.5f else it } else sound.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / sound.getStreamMaxVolume(AudioManager.STREAM_MUSIC) + boost / 100f
                }
                if (kind == 4) return true
                if (kind == 3) {   // the whole width is two minutes; the film moves when the finger lifts
                    val by = ((b.x - a.x) / root.width * 120_000).toLong(); swipe = (from.toLong() + by).coerceIn(0L, max(0L, length - 2000))
                    hint("${clock(swipe)}   ${if (by < 0) "−" else "+"}${clock(abs(by))}"); return true
                }
                val v = (from + moved * 1.3f).coerceIn(0f, if (kind == 2) loudest() else 1f)
                if (kind == 1) { window.attributes = window.attributes.apply { screenBrightness = max(0.01f, v) }; hint("Brightness ${(v * 100).toInt()}%") }
                else if (kind == 2) { if (muted && moved > 0) mute(false); volume(v) }
                return true
            }
        })
        val listen = View.OnTouchListener { _, e ->
            g.onTouchEvent(e)
            if (e.pointerCount > 1) swipe = -1
            if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) {
                if (held) { held = false; player?.rate = speed; hint.visibility = View.GONE }
                if (swipe >= 0 && e.actionMasked == MotionEvent.ACTION_UP) seek(swipe, true)
                swipe = -1
                val light = window.attributes.screenBrightness; if (light >= 0) "%.2f".format(java.util.Locale.US, light).let { if (it != set["bright"]) set["bright"] = it }
            }
            true
        }
        catcher.setOnTouchListener(listen); controls.setOnTouchListener(listen)
    }

    /** The picture above the finger on the seek bar. */
    private fun peek(b: SeekBar, t: Long) {
        val c = clips.getOrNull(at) ?: return; if (!set.on("preview")) return
        val x = IntArray(2); b.getLocationInWindow(x); val w = dp(176); val pos = x[0] + b.paddingLeft + (b.width - b.paddingLeft - b.paddingRight) * b.progress / 1000
        picture.translationX = (pos - w / 2).coerceIn(dp(12), max(dp(12), root.width - w - dp(12))).toFloat()
        val p = preview ?: Preview(applicationContext, c.uri) { f -> if (dragging && f != null) { picture.setImageBitmap(f); picture.visibility = View.VISIBLE } else picture.visibility = View.GONE }.also { preview = it }
        p.at(t)
    }

    // ---- sleep timer
    private val doze = Runnable { sleepAt = 0; save(); wantPlay = false; if (behind) remote("stop") else { player?.let { if (it.isPlaying) it.pause() }; hint("Sleep timer: good night") } }
    private fun sleepIn(minutes: Int) { main.removeCallbacks(doze); sleepAtEnd = false; sleepAt = 0; if (minutes > 0) { sleepAt = System.currentTimeMillis() + minutes * 60_000L; main.postDelayed(doze, minutes * 60_000L) } }

    private fun showPlaying() { val on = player?.isPlaying == true; playButton.setImageResource(if (on) R.drawable.pause else R.drawable.play); if (!on) ring(false)
        // The screen may go dark on its own once nothing is playing.
        if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (Build.VERSION.SDK_INT >= 26 && isInPictureInPictureMode) try { setPictureInPictureParams(pipParams()) } catch (e: Exception) { } }
    private fun paint() { val t = if (target >= 0) target else time; now.text = clock(t); total.text = if (set.on("timeleft")) "−" + clock(length - t) else clock(length); if (!dragging && length > 0) bar.progress = (t * 1000 / length).toInt() }
    private val clearHint = Runnable { hint.visibility = View.GONE }
    private var grabbed = 0L
    /** While the bar is being pulled: where the finger is, and how far that is from where it started. Stays as long as the finger does. */
    private fun scrub(t: Long) { hint.text = "${clock(t)}   ${if (t < grabbed) "−" else "+"}${clock(abs(t - grabbed))}"; hint.visibility = View.VISIBLE; main.removeCallbacks(clearHint) }
    private fun hint(s: String) { hint.text = s; hint.visibility = View.VISIBLE; main.removeCallbacks(clearHint); main.postDelayed(clearHint, 900) }
    private val sleep = Runnable { if (dragging || panel.isNotEmpty() || (player?.isPlaying != true && !locked)) wakeLater() else hide() }
    private fun wakeLater() { main.removeCallbacks(sleep); main.postDelayed(sleep, 3500) }
    private fun wake() {
        val first = !shown; shown = true
        controls.visibility = if (locked) View.GONE else View.VISIBLE; unlock.visibility = if (locked) View.VISIBLE else View.GONE
        if (first && !locked && !root.isInTouchMode) playButton.requestFocus()
        paint(); wakeLater()
    }
    private fun hide() { shown = false; controls.visibility = View.GONE; unlock.visibility = View.GONE; fullScreen() }

    private fun closeMenu() {
        val was = panel; panel = ""; menuBox.visibility = View.GONE; if (was.isNotEmpty()) wake()
    }
    private var startedAt = 0L
    private fun open(what: String) { if (panel == what) { closeMenu(); return }; panel = what; menuBox.visibility = View.VISIBLE; menuBox.scrollTo(0, 0); drawMenu(); if (!root.isInTouchMode) (0 until menu.childCount).map { menu.getChildAt(it) }.firstOrNull { it.isSelected || it.isFocusable }?.requestFocus() ?: menu.requestFocus(View.FOCUS_DOWN); if (what == "eps") menuBox.post { menu.findViewWithTag<View>("now")?.let { v -> menuBox.scrollTo(0, max(0, (v.parent as View).top - dp(60))) } } }
    /** Like on YouTube: a bar, a small step on each side, and the usual speeds below. */
    private fun speedBar() {
        val label = text("", 22f, bold = true).apply { gravity = Gravity.CENTER; setPadding(0, dp(12), 0, 0) }; val chips = ArrayList<Pair<Float, TextView>>()
        fun name(x: Float) = "%.2f".format(java.util.Locale.US, x).trimEnd('0').trimEnd('.') + "×"
        val slide = SeekBar(this).apply { max = 35; progressTintList = ColorStateList.valueOf(LINE); thumbTintList = ColorStateList.valueOf(Color.WHITE); progressBackgroundTintList = ColorStateList.valueOf(0x66FFFFFF); contentDescription = "Speed"; setPadding(dp(16), dp(14), dp(16), dp(14)); keyProgressIncrement = 1 }
        fun use(x: Float, move: Boolean = true) {
            speed = ((x * 20).roundToInt() / 20f).coerceIn(0.25f, 2f); player?.rate = speed; label.text = name(speed); slide.contentDescription = "Speed ${name(speed)}"; if (move) slide.progress = (speed * 20).roundToInt() - 5
            for ((v, t) in chips) { val on = abs(v - speed) < 0.01f; t.background = chip(on); t.setTextColor(if (on) 0xFF0C0F14.toInt() else Color.WHITE) }
        }
        slide.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener { override fun onProgressChanged(b: SeekBar, v: Int, user: Boolean) { if (user) use((v + 5) / 20f, false) }; override fun onStartTrackingTouch(b: SeekBar) { b.parent.requestDisallowInterceptTouchEvent(true) }; override fun onStopTrackingTouch(b: SeekBar) { } })
        fun step(s: String, by: Float, d: String) = text(s, 22f, bold = true).apply { gravity = Gravity.CENTER; background = touch(); isClickable = true; isFocusable = true; contentDescription = d; setOnClickListener { use(speed + by) } }
        menu.addView(label); menu.addView(row().apply { addView(step("−", -0.05f, "Slower"), LinearLayout.LayoutParams(dp(48), dp(48))); addView(slide, LinearLayout.LayoutParams(0, -2, 1f)); addView(step("+", 0.05f, "Faster"), LinearLayout.LayoutParams(dp(48), dp(48))) }, LinearLayout.LayoutParams(-1, -2))
        val line = row().apply { setPadding(dp(4), 0, dp(4), dp(10)) }
        for (v in listOf(0.5f, 1f, 1.25f, 1.5f, 2f)) line.addView(text(if (v == 1f) "1×" else name(v), 13f, bold = true).apply { gravity = Gravity.CENTER; isClickable = true; isFocusable = true; setOnClickListener { use(v) }; chips.add(Pair(v, this)) }, LinearLayout.LayoutParams(0, dp(38), 1f).apply { setMargins(dp(3), 0, dp(3), 0) })
        menu.addView(line, LinearLayout.LayoutParams(-1, -2)); slide.progress = (speed.coerceIn(0.25f, 2f) * 20).roundToInt() - 5; label.text = name(speed); for ((v, t) in chips) { val on = abs(v - speed) < 0.01f; t.background = chip(on); t.setTextColor(if (on) 0xFF0C0F14.toInt() else Color.WHITE) }
    }
    /** A name with a switch at its end. */
    private fun toggleRow(name: String, on: Boolean, act: (Boolean) -> Unit) = menu.addView(switch(name, on, act), LinearLayout.LayoutParams(-1, -2))
    private fun switch(name: String, on: Boolean, act: (Boolean) -> Unit) = android.widget.Switch(this).apply {
        text = name; isChecked = on; textSize = 16f; setTextColor(Color.WHITE); typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL); background = touch(); minHeight = dp(52); setPadding(dp(16), dp(6), dp(14), dp(6)); isFocusable = true
        fun pillShape(c: Int, w: Int, h: Int) = GradientDrawable().apply { setColor(c); cornerRadius = dp(h) / 2f; setSize(dp(w), dp(h)) }
        trackDrawable = StateListDrawable().apply { addState(intArrayOf(android.R.attr.state_checked), pillShape(LINE, 48, 28)); addState(intArrayOf(), pillShape(0x4DFFFFFF, 48, 28)) }
        thumbDrawable = android.graphics.drawable.InsetDrawable(pillShape(Color.WHITE, 22, 22), dp(3)); trackTintList = null; thumbTintList = null; switchMinWidth = dp(48); showText = false
        setOnCheckedChangeListener { v, x -> v.post { act(x) } }
    }
    /** How strong Clean voice is; heard while the finger moves. */
    private fun voiceBar() {
        val label = text("", 14f, DIM).apply { setPadding(dp(16), dp(2), dp(12), 0) }
        val slide = SeekBar(this).apply { max = 9; progressTintList = ColorStateList.valueOf(LINE); thumbTintList = ColorStateList.valueOf(Color.WHITE); progressBackgroundTintList = ColorStateList.valueOf(0x66FFFFFF); setPadding(dp(16), dp(14), dp(16), dp(14)); keyProgressIncrement = 1 }
        fun name(l: Int) { label.text = "Strength: $l%"; slide.contentDescription = "Clean voice strength $l percent" }
        fun use(l: Int, move: Boolean = true) { val x = l.coerceIn(10, 100); set["voicelevel"] = x.toString(); name(x); if (move) slide.progress = x / 10 - 1; player?.let { voices(it) } }
        slide.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener { override fun onProgressChanged(b: SeekBar, v: Int, user: Boolean) { if (user) use((v + 1) * 10, false) }; override fun onStartTrackingTouch(b: SeekBar) { b.parent.requestDisallowInterceptTouchEvent(true) }; override fun onStopTrackingTouch(b: SeekBar) { } })
        fun step(s: String, by: Int, d: String) = text(s, 22f, bold = true).apply { gravity = Gravity.CENTER; background = touch(); isClickable = true; isFocusable = true; contentDescription = d; setOnClickListener { use(strength(set) + by) } }
        menu.addView(label); menu.addView(row().apply { addView(step("−", -10, "Weaker"), LinearLayout.LayoutParams(dp(48), dp(48))); addView(slide, LinearLayout.LayoutParams(0, -2, 1f)); addView(step("+", 10, "Stronger"), LinearLayout.LayoutParams(dp(48), dp(48))) }, LinearLayout.LayoutParams(-1, -2))
        val l = strength(set); slide.progress = l / 10 - 1; name(l)
    }
    private fun chip(on: Boolean, radius: Int = 19) = StateListDrawable().apply { addState(intArrayOf(android.R.attr.state_focused), box(if (on) Color.WHITE else 0x40FFFFFF, radius).apply { setStroke(dp(2), LINE) }); addState(intArrayOf(), if (on) box(Color.WHITE, radius) else glass(0x1FFFFFFF, radius)) }
    /** One box for each episode, two beside each other when the names are short. */
    private fun episodeBoxes() {
        val cut = Regex("^(Season \\S+) (Episode .+)$"); fun short(c: Clip) = cut.find(c.label)?.groupValues?.get(2) ?: c.label.ifEmpty { c.name }
        var i = 0
        while (i < clips.size) {
            val g = clips[i].group; var end = i; while (end < clips.size && clips[end].group == g) end++
            if (g.isNotEmpty()) menu.addView(text(g, 14f, DIM).apply { setPadding(dp(12), dp(14), dp(12), dp(6)) })
            val wide = (i until end).any { short(clips[it]).length > 16 }; val per = if (wide) 1 else 2
            for (from in i until end step per) menu.addView(row().apply {
                for (n in from until from + per) addView(if (n >= end) View(this@PlayerActivity) else text(short(clips[n]), 15f, if (n == at) 0xFF0C0F14.toInt() else Color.WHITE, true).apply {
                    background = chip(n == at, 14); gravity = Gravity.CENTER_VERTICAL; setPadding(dp(14), dp(10), dp(12), dp(10)); minHeight = dp(54); maxLines = 3; isClickable = true; isFocusable = true; if (n == at) { tag = "now"; isSelected = true }
                    setOnClickListener { val by = n - at; if (by != 0) { closeMenu(); go(by) } else closeMenu() }
                }, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) })
            }, LinearLayout.LayoutParams(-1, -2))
            i = end
        }
    }
    private fun drawMenu() {
        val p = player; val focus = menu.focusedChild?.let { menu.indexOfChild(it) } ?: -1; menu.removeAllViews()
        fun head(s: String) = menu.addView(text(s, 14f, DIM).apply { setPadding(dp(16), dp(14), dp(12), dp(4)) })
        fun pick(s: String, on: Boolean, act: () -> Unit) = menu.addView(button(s) { act(); if (panel.isNotEmpty()) drawMenu() }.apply {
            gravity = Gravity.START or Gravity.CENTER_VERTICAL; isSelected = on; setPaddingRelative(dp(if (on) 14 else 44), dp(12), dp(12), dp(12))
            if (on) { setTextColor(LINE); setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.check, 0, 0, 0); compoundDrawablePadding = dp(8); compoundDrawableTintList = ColorStateList.valueOf(LINE) }
        }, LinearLayout.LayoutParams(-1, -2))
        fun named(l: List<MediaPlayer.TrackDescription>): List<Pair<MediaPlayer.TrackDescription, String>> { val n = l.map { language(it.name) }; return l.mapIndexed { i, t -> Pair(t, if (n.count { it == n[i] } > 1) "${n[i]} ${n.take(i + 1).count { it == n[i] }}" else n[i]) } }
        when (panel) {
            "audio" -> { head("Audio"); val l = named(real(p?.audioTracks)); if (l.isEmpty()) head("This file has no sound"); for ((t, s) in l) pick(s, p?.audioTrack == t.id) { touchedAudio = true; p?.setAudioTrack(t.id); remember("a", language(t.name)) } }
            "subs" -> {
                head("Subtitles"); val cur = p?.spuTrack ?: -1; pick("Off", cur < 0) { touchedSubs = true; p?.setSpuTrack(-1); set["subs"] = ""; remember("s", "") }
                for ((t, s) in named(real(p?.spuTracks))) pick(s, cur == t.id) { touchedSubs = true; p?.setSpuTrack(t.id); set["subs"] = language(t.name); remember("s", language(t.name)) }
                val own = clips.getOrNull(at)?.let { ownSub(it.id) }
                pick(if (own == null) "Add a subtitle file…" else "Choose another subtitle file…", false) { askSub() }; if (own != null) pick("Remove my subtitle file", false) { own.delete(); reload() }
                head("Text size"); val z = set["subsize"]
                for ((k, s) in listOf("75" to "Small", "100" to "Normal", "133" to "Large", "175" to "Very large")) pick(s, z == k) { if (z != k) { set["subsize"] = k; reload() } }
                head("Timing: " + if (delay == 0L) "as in the file" else "%.1f s %s".format(abs(delay) / 1e6, if (delay > 0) "later" else "earlier"))
                pick("Show 0.5 s earlier", false) { delay -= 500_000; p?.setSpuDelay(delay) }; pick("Show 0.5 s later", false) { delay += 500_000; p?.setSpuDelay(delay) }
            }
            "eps" -> episodeBoxes()
            "sleep" -> {
                val left = ((sleepAt - System.currentTimeMillis()) / 60_000 + 1).toInt(); head("Sleep timer" + if (sleepAt > 0) ": $left min left" else "")
                pick("Off", sleepAt == 0L && !sleepAtEnd) { sleepIn(0) }; for (m in listOf(15, 30, 60)) pick("In $m minutes", false) { sleepIn(m); hint("Stops in $m minutes") }
                pick(if (nextClip() != null) "At the end of this episode" else "At the end of this video", sleepAtEnd) { sleepIn(0); sleepAtEnd = true; hint("Stops at the end") }
            }
            "more" -> {
                head("Speed"); speedBar()
                head("Sound"); toggleRow("Clean voice", set.on("nightsound")) { on -> set["nightsound"] = if (on) "1" else "0"; player?.let { voices(it) }; drawMenu() }; if (set.on("nightsound")) voiceBar()
                clips.getOrNull(at)?.takeIf { series(it) && !app.profiles.current.kids }?.let { c -> head("This series"); toggleRow("Smart download", app.store.smart(c.title)) { on -> app.store.track(c.title, "m", if (on) "1" else "0"); if (on) smartSoon(SMART_WAIT); drawMenu() } }
                val t = clips.getOrNull(at)?.title; if (t != null && !behind) { val fixed = app.store.track(t, "d") == "soft"; head("Picture"); pick("Fix wrong colours", fixed) { app.store.track(t, "d", if (fixed) "" else "soft"); reload() } }
                head("Audio sync: " + if (audioDelay == 0L) "as in the file" else "%.2f s %s".format(abs(audioDelay) / 1e6, if (audioDelay > 0) "later" else "earlier"))
                pick("Sound 0.05 s earlier", false) { audioDelay -= 50_000; p?.setAudioDelay(audioDelay) }; pick("Sound 0.05 s later", false) { audioDelay += 50_000; p?.setAudioDelay(audioDelay) }
            }
        }
        if (focus >= 0) menu.getChildAt(min(focus, menu.childCount - 1))?.requestFocus()
    }

    // ---- remote control and keyboard
    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        val k = e.keyCode
        if (!app.isTv && (k == KeyEvent.KEYCODE_VOLUME_UP || k == KeyEvent.KEYCODE_VOLUME_DOWN)) { if (e.action == KeyEvent.ACTION_DOWN) louder(if (k == KeyEvent.KEYCODE_VOLUME_UP) 1 else -1); return true }
        if (e.action != KeyEvent.ACTION_DOWN || k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_VOLUME_UP || k == KeyEvent.KEYCODE_VOLUME_DOWN || k == KeyEvent.KEYCODE_VOLUME_MUTE) return super.dispatchKeyEvent(e)
        when (k) {
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_SPACE -> { if (!locked && e.repeatCount == 0) toggle(); return true }
            KeyEvent.KEYCODE_MEDIA_PLAY -> { if (player?.isPlaying == false) toggle(); return true }
            KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.KEYCODE_MEDIA_STOP -> { if (player?.isPlaying == true) toggle(); return true }
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> { jump(30_000); return true }
            KeyEvent.KEYCODE_MEDIA_REWIND -> { jump(-30_000); return true }
        }
        if (trouble.visibility == View.VISIBLE || panel.isNotEmpty()) return super.dispatchKeyEvent(e)
        if (!shown && !locked) when (k) {
            KeyEvent.KEYCODE_DPAD_LEFT -> { jump(-skip, true); skipHint(-skip); return true }
            KeyEvent.KEYCODE_DPAD_RIGHT -> { jump(skip, true); skipHint(skip); return true }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> { wake(); playButton.requestFocus(); return true }
        }
        wake()
        return super.dispatchKeyEvent(e)
    }
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { if (locked) { wake(); hint("Tap Unlock first") } else if (panel.isNotEmpty()) closeMenu() else if (shown && app.isTv && player?.isPlaying == true) hide() else @Suppress("DEPRECATION") super.onBackPressed() }

    // ---- the phone around it
    private val focus = AudioManager.OnAudioFocusChangeListener { c -> main.post { if ((c == AudioManager.AUDIOFOCUS_LOSS || c == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) && player?.isPlaying == true) toggle() } }
    private val unplugged = object : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) { if (player?.isPlaying == true) toggle() } }

    private fun fullScreen() {
        if (Build.VERSION.SDK_INT >= 30) { window.setDecorFitsSystemWindows(false); window.insetsController?.apply { hide(WindowInsets.Type.systemBars()); systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE } }
        else @Suppress("DEPRECATION") { window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION }
    }
    override fun onWindowFocusChanged(has: Boolean) { super.onWindowFocusChanged(has); if (has) fullScreen() }
    override fun onPictureInPictureModeChanged(on: Boolean, c: Configuration) {
        super.onPictureInPictureModeChanged(on, c)
        if (on) { clearTip.run(); closeMenu(); hide(); hint.visibility = View.GONE } else if (stopped) finish() else wake()   // closed with its cross, not opened again
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (set.on("pip") && !app.isTv && player?.isPlaying == true && !locked && Build.VERSION.SDK_INT >= 26 && packageManager.hasSystemFeature("android.software.picture_in_picture")) enterPip()
    }
    override fun onNewIntent(i: Intent) { super.onNewIntent(i) }   // tapping the notification only brings the player back

    override fun onStart() {
        super.onStart(); floated = false; stopped = false
        if (!noisy) { registerReceiver(unplugged, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)); noisy = true }
        if (behind) {   // it played on as sound only: the picture comes back where the sound is
            val on = player?.isPlaying == true; behind = false; SoundService.hide(this)
            if (clips.isNotEmpty() && trouble.visibility != View.VISIBLE) { save(); begin(time); wantPlay = on }
        }
        // Coming back: a fresh player at the same place, paused as it was left.
        else if (player == null && clips.isNotEmpty() && trouble.visibility != View.VISIBLE) { val t = time; begin(t); wantPlay = false }
    }
    override fun onResume() { super.onResume(); floated = false }
    private fun staysAsSound() = set.on("background") && !isFinishing && !floated && player != null && wantPlay
    override fun onPause() {
        super.onPause(); save()
        if (isInPictureInPictureMode) { floated = true; return }
        if (!staysAsSound() && player?.isPlaying == true) { wantPlay = false; player?.pause() }
    }
    override fun onStop() {
        super.onStop(); save(); stopped = true
        if (staysAsSound() && SoundService.show(this)) {
            behind = true; val p = player
            try { p?.setVideoTrackEnabled(false); p?.detachViews() } catch (e: Exception) { }
            return
        }
        away()
        if (floated && !(Build.VERSION.SDK_INT >= 24 && isInPictureInPictureMode)) finish()   // the small window was closed
    }
    private fun away() {
        close()
        if (noisy) { unregisterReceiver(unplugged); noisy = false }
        @Suppress("DEPRECATION") sound.abandonAudioFocus(focus)
    }
    /** From the notification. */
    fun remote(what: String) = main.post {
        if (!alive) return@post
        if (what == "stop") { wantPlay = false; save(); SoundService.hide(this); if (behind) { behind = false; away() } } else toggle()
    }
    val soundTitle: String get() = clips.getOrNull(at)?.let { listOf(it.name, it.label).filter { x -> x.isNotEmpty() }.joinToString(", ") } ?: ""
    val sounding: Boolean get() = player?.isPlaying == true

    override fun onDestroy() {
        alive = false; main.removeCallbacksAndMessages(null); try { unregisterReceiver(pipKeys) } catch (e: Exception) { }; if (Remote.player === this) Remote.player = null
        if (behind) { behind = false; SoundService.hide(this) }
        if (seenFile.isEmpty() && length > 60_000 && time > length * 0.97) seenToEnd()
        away(); val d = app.downloads; if (Remote.player == null && d.playing == clips.getOrNull(at)?.id) d.playing = ""; closer.execute { d.expire() }; super.onDestroy()
    }
}
