package app.porda

import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import kotlin.math.min

/** One piece of a file: everything from [start] up to [pos] is on the phone, [end] is the first byte after it. */
class Part(val start: Long, @Volatile var pos: Long, val end: Long) { val done: Boolean get() = pos >= end }

/** Fetches a file over several connections at once and remembers how far each one came. */
class Parts(private val url: String, val size: Long, private val note: File) {
    @Volatile var list: List<Part> = emptyList(); private set
    val got: Long get() = list.sumOf { it.pos - it.start }
    val finished: Boolean get() = list.isNotEmpty() && list.all { it.done }

    /** @param have what a download from before (one connection, no note) already has. @param real length of the file on disk */
    fun open(have: Long, connections: Int, real: Long) {
        try {
            val l = note.readLines(); val h = l[0].split(' ')
            if (h[0].toLong() == size) {
                val p = l.drop(1).filter { it.isNotBlank() }.map { x -> x.split(' ').let { Part(it[0].toLong(), it[1].toLong(), it[2].toLong()) } }
                // The note is only worth something when it covers the file and the file still holds it.
                if (p.isNotEmpty() && p.first().start == 0L && p.last().end == size && p.zipWithNext().all { (a, b) -> a.end == b.start } && p.all { it.pos in it.start..it.end && (it.pos == it.start || it.pos <= real) }) { list = p; return }
            }
        } catch (e: Exception) { }
        val from = have.coerceIn(0, size); // More pieces than connections: one that finishes early takes the next piece, so all stay busy to the end.
        val n = if (size - from < 16_000_000) 1 else connections.coerceIn(1, 16).let { if (it == 1) 1 else it * 3 }; val l = ArrayList<Part>()
        if (from > 0) l.add(Part(0, from, from))
        for (i in 0 until n) { val a = from + (size - from) * i / n; val b = from + (size - from) * (i + 1) / n; if (b > a) l.add(Part(a, a, b)) }
        list = l
    }
    fun save() { val t = File(note.path + ".tmp"); t.writeText("$size\n" + list.joinToString("\n") { "${it.start} ${it.pos} ${it.end}" }); if (!t.renameTo(note)) { note.delete(); t.renameTo(note) } }

    /** Runs until the file is complete, [alive] says stop, or the network gives up (then it throws). [tick] is called four times a second. */
    fun load(out: FileChannel, connections: Int, alive: () -> Boolean, tick: () -> Unit) {
        val left = ConcurrentLinkedQueue(list.filter { !it.done }); val open = ConcurrentHashMap.newKeySet<HttpURLConnection>(); val problem = AtomicReference<IOException?>()
        val go = { alive() && problem.get() == null }
        val crew = List(min(connections.coerceIn(1, 16), left.size)) {
            thread(name = "part") {
                while (go()) { val p = left.poll() ?: break; try { one(p, out, open, go) } catch (e: IOException) { problem.compareAndSet(null, e) } catch (e: Exception) { problem.compareAndSet(null, IOException(e)) } }
            }
        }
        var saved = System.currentTimeMillis()
        try {
            while (crew.any { it.isAlive }) {
                for (t in crew) if (t.isAlive) { t.join(250); break }
                tick()
                if (System.currentTimeMillis() - saved > 2000) { saved = System.currentTimeMillis(); save() }
                if (!go()) open.forEach { try { it.disconnect() } catch (e: Exception) { } }   // wakes a connection that hangs
            }
        } finally { save() }
        if (alive()) problem.get()?.let { throw it }
    }

    private fun one(p: Part, out: FileChannel, open: MutableSet<HttpURLConnection>, go: () -> Boolean) {
        val c = Net.open(url, 20000); open.add(c)
        try {
            c.setRequestProperty("Range", "bytes=${p.pos}-${p.end - 1}")
            val code = c.responseCode
            if (code != 206 && !(code == 200 && p.pos == 0L)) throw IOException("answer $code")
            c.getHeaderField("Content-Range")?.substringAfter('/')?.toLongOrNull()?.let { if (it != size) throw Changed(it) }
            val b = ByteArray(256 * 1024)
            c.inputStream.use { s ->
                while (!p.done && go()) {
                    val n = s.read(b, 0, min(b.size.toLong(), p.end - p.pos).toInt()); if (n < 0) throw IOException("broke off")
                    val w = ByteBuffer.wrap(b, 0, n); var at = p.pos
                    try { while (w.hasRemaining()) at += out.write(w, at) } catch (e: IOException) { throw NoRoom(e) }
                    p.pos = at
                }
            }
        } finally { open.remove(c); c.disconnect() }
    }
    class NoRoom(e: IOException) : IOException(e)
    class Changed(val size: Long) : IOException("the file was replaced on the server")
}
