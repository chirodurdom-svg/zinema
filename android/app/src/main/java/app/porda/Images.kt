package app.porda

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.concurrent.Semaphore

/** Posters: fetched once, made small, kept on the phone. */
class Images(private val dir: File) {
    private val slots = Semaphore(6, true)
    private var made = 0

    companion object { /** The smooth, out-of-focus picture behind a title. */ const val SOFT = 41; /** As sharp as the poster allows. */ const val FULL = 1080 }

    fun get(t: Title, width: Int): File {
        if (t.poster.isEmpty()) throw IOException("no picture")
        val f = File(dir, "${t.id}-${hash(t.poster).substring(0, 6)}-$width.jpg")
        if (f.length() > 0) { f.setLastModified(System.currentTimeMillis()); return f }
        slots.acquire()
        try {
            if (f.length() > 0) return f
            val raw = fetch("http://${t.host}${t.poster}")
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(raw, 0, raw.size, o)
            if (o.outWidth <= 0) throw IOException("not a picture")
            var s = 1; while (o.outWidth / (s * 2) >= width) s *= 2
            val b = BitmapFactory.decodeByteArray(raw, 0, raw.size, BitmapFactory.Options().apply { inSampleSize = s }) ?: throw IOException("not a picture")
            fun to(x: Bitmap, w: Int) = if (w == x.width) x else Bitmap.createScaledBitmap(x, w, maxOf(1, x.height * w / x.width), true)
            // Growing in small steps keeps it smooth; growing in one step shows squares.
            val small = if (width == SOFT) listOf(28, 56, 112, 224, 360).fold(b) { x, w -> to(x, w) } else to(b, minOf(width, b.width))
            dir.mkdirs(); val tmp = File(dir, f.name + "." + Thread.currentThread().id)
            tmp.outputStream().use { small.compress(Bitmap.CompressFormat.JPEG, if (width >= FULL) 90 else 84, it) }
            if (!tmp.renameTo(f)) { tmp.delete(); if (f.length() == 0L) throw IOException("could not keep the picture") }
            if (small !== b) small.recycle(); b.recycle()
            synchronized(this) { if (++made % 200 == 0) trim() }
            return f
        } finally { slots.release() }
    }

    // The media servers sometimes leave a request hanging: give up early and ask again.
    private fun fetch(url: String): ByteArray {
        var n = 1
        while (true) try {
            val c = Net.open(url, 6000)
            try {
                if (c.responseCode != 200) throw IOException("picture ${c.responseCode}")
                val o = ByteArrayOutputStream(200_000); c.inputStream.use { it.copyTo(o) }; return o.toByteArray()
            } finally { c.disconnect() }
        } catch (e: IOException) { if (n++ == 3) throw e; Thread.sleep(300) }
    }

    private fun trim() {
        val l = dir.listFiles()?.sortedBy { it.lastModified() } ?: return
        var sum = l.sumOf { it.length() }
        for (f in l) { if (sum < 160_000_000) break; sum -= f.length(); f.delete() }
    }
}
