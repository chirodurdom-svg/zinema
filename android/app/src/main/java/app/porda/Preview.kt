package app.porda

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.LruCache
import java.util.concurrent.Executors

/** Small pictures for the seek bar. One at a time and only the newest wish; it gives up by itself on films the phone is too slow for. */
class Preview(private val context: Context, private val uri: Uri, private val show: (Bitmap?) -> Unit) {
    private val work = Executors.newSingleThreadExecutor { Thread(it, "preview").apply { priority = Thread.MIN_PRIORITY } }
    private val main = Handler(Looper.getMainLooper()); private val kept = LruCache<Long, Bitmap>(40)
    @Volatile private var wish = -1L; @Volatile private var closed = false
    private var reader: MediaMetadataRetriever? = null; private var slow = 0

    fun at(ms: Long) {
        if (closed) return; val k = ms / 10_000; kept.get(k)?.let { wish = -1; show(it); return }
        val idle = wish < 0; wish = k; if (idle) try { work.execute { run() } } catch (e: Exception) { }
    }
    private fun run() {
        while (!closed) {
            val k = wish; if (k < 0 || slow >= 2) { wish = -1; return }
            val t = SystemClock.elapsedRealtime()
            val b = try {
                val r = reader ?: MediaMetadataRetriever().also { if (uri.scheme == "http") it.setDataSource(uri.toString(), mapOf("User-Agent" to "FilmApp")) else it.setDataSource(context, uri); reader = it }
                if (Build.VERSION.SDK_INT >= 27) r.getScaledFrameAtTime(k * 10_000_000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 320, 180) else r.getFrameAtTime(k * 10_000_000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)?.let { f -> Bitmap.createScaledBitmap(f, 320, maxOf(1, 320 * f.height / f.width), true) }
            } catch (e: Throwable) { slow = 2; null }
            if (b == null || SystemClock.elapsedRealtime() - t > 2500) slow++ else slow = 0
            if (b != null) kept.put(k, b)
            if (wish == k) { wish = -1; main.post { if (!closed) show(b) }; return }
        }
    }
    fun close() { closed = true; try { work.execute { try { reader?.release() } catch (e: Exception) { } }; work.shutdown() } catch (e: Exception) { } }
}
