package app.porda

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.io.RandomAccessFile

/** Downloads a real file over four connections, stops halfway, goes on, and compares it with a plain download. */
class PartsTest {
    @Test fun stopAndGoOn() {
        val s = File("src/main/assets/library/tv~qlBOhzhdKVa.tsv").let { Library(File("build/none")).read(it.inputStream())!! }
        val v = s.titles.filter { it.n in 3..12 }.take(6).flatMap { t -> Parse.build(s.cat, t.host, s.root, Net.tree(t.host, t.dir), true).flatMap { it.files } }.filter { it.size > 40_000_000 }.minByOrNull { it.size }!!
        val url = "http://${s.host}${v.href}"; val f = File("build/part.bin"); val n = File("build/part.note"); f.delete(); n.delete(); println("${v.name} ${v.size / 1000000} MB")
        fun go(connections: Int, stopAt: Long): Parts { val p = Parts(url, v.size, n); p.open(if (n.exists()) 0 else f.length(), connections, f.length()); RandomAccessFile(f, "rw").use { p.load(it.channel, connections, { p.got < stopAt }) {} }; return p }
        // the way version 1.3 left a half download: one stretch from the start, no note
        Net.open(url, 20000).apply { setRequestProperty("Range", "bytes=0-4999999") }.inputStream.use { i -> f.outputStream().use { i.copyTo(it) } }
        val a = go(8, v.size / 2); println("stopped at ${a.got} in ${a.list.size} parts"); assertFalse(a.finished); assertTrue(a.got >= v.size / 2)
        val b = go(2, Long.MAX_VALUE); assertTrue(b.finished); assertEquals(v.size, f.length())
        val md = { i: java.io.InputStream -> val d = java.security.MessageDigest.getInstance("MD5"); val x = ByteArray(1 shl 16); i.use { while (true) { val k = it.read(x); if (k < 0) break; d.update(x, 0, k) } }; d.digest().joinToString("") { "%02x".format(it) } }
        assertEquals(md(Net.open(url, 20000).inputStream), md(f.inputStream())); println("same bytes")
        n.writeText("damaged"); val c = Parts(url, v.size, n); c.open(0, 4, 0); assertEquals(0L, c.got); assertEquals(12, c.list.size)
        val lost = Parts("http://${s.host}/nothing.mkv", 50_000_000, File("build/x.note")); lost.open(0, 4, 0)
        assertThrows(java.io.IOException::class.java) { RandomAccessFile(File("build/x.bin"), "rw").use { lost.load(it.channel, 4, { true }) {} } }
        f.delete(); n.delete(); File("build/x.bin").delete(); File("build/x.note").delete()
    }
}
