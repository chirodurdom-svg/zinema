package app.porda

import org.junit.Assert.*
import org.junit.Test
import java.io.File

/** Runs the app's library against the real media servers and against the website's own list. */
class LibraryTest {
    private val shipped = File("src/main/assets/library"); private val snapshot = File("build/library")   // made aside and copied when it is whole: other tests read the shipped one meanwhile

    @Test fun syncAndCompare() {
        val lib = Library(snapshot); var t = System.currentTimeMillis()
        snapshot.deleteRecursively(); lib.sync()
        println("full sync ${lib.state.titles.size} titles ${System.currentTimeMillis() - t} ms, error='${lib.error}'"); assertEquals("", lib.error)
        t = System.currentTimeMillis(); lib.sync(); println("second sync ${System.currentTimeMillis() - t} ms, new ${lib.fresh}")
        val again = Library(snapshot); t = System.currentTimeMillis(); again.load(); println("load ${System.currentTimeMillis() - t} ms, ${snapshot.listFiles()!!.sumOf { it.length() } / 1000} kB")
        assertEquals(lib.state.titles.size, again.state.titles.size)
        val now = snapshot.listFiles()!!; now.forEach { f -> val t = File(shipped, f.name + ".tmp"); f.copyTo(t, true); File(shipped, f.name).let { o -> if (!t.renameTo(o)) { o.delete(); t.renameTo(o) } } }; shipped.listFiles()!!.filter { o -> now.none { it.name == o.name } }.forEach { it.delete() }
        // id  title  year  end  show  sub  res  cam  audio  poster  n : written by the website's code
        val site = File("build/site.tsv").readLines().map { it.split('\t') }.associateBy { it[0] }
        var missing = 0; var differ = 0
        for (i in again.state.titles) {
            val s = site[i.id]; if (s == null) { if (missing++ < 5) println("only in app: ${i.cat} ${i.title} ${i.dir}"); continue }
            val mine = listOf(i.id, i.title, i.year, i.end, i.show, i.sub, i.res, i.cam, i.audio, i.poster, i.n).map { it.toString() }
            if (mine != s) if (differ++ < 12) println("differs:\n  app  $mine\n  site $s")
        }
        println("site ${site.size}, app ${again.state.titles.size}, only in app $missing, only on site ${site.keys.count { it !in again.state.byId }}, different $differ")
        for (q in listOf("interstellar", "intersteler", "spiderman", "dhoom", "breaking bad")) { t = System.nanoTime(); val r = again.search(q, "", 3); println("$q ${(System.nanoTime() - t) / 1000000} ms ${r.take(230)}") }
        t = System.nanoTime(); val h = again.home(); println("home ${(System.nanoTime() - t) / 1000000} ms ${h.length} chars"); File("build/home.json").writeText(h); File("build/status.json").writeText(again.status())
        File("build/list.json").writeText(again.list("hindi", "2026", "recent", 0))
        val pick = listOf("hindi", "tv", "wrestling", "south").map { c -> again.state.byCat[c]!!.let { it[it.size / 3] } } + again.state.titles.filter { !it.dir.endsWith("/") }.take(1) + again.state.titles.first { it.id == "UtKiLMEOJYX" }
        for (i in pick) { t = System.currentTimeMillis(); val j = again.item(i.id)!!; println("item ${i.title}: ${again.detail(i.id)!!.files.size} files of ${i.n}, ${System.currentTimeMillis() - t} ms"); assertEquals(i.n, again.detail(i.id)!!.files.size); File("build/item-${i.id}.json").writeText(j) }
    }

    /** The packed genres, with the real list. Writes what the pages would get to build/. */
    @Test fun realGenres() {
        val f = File("src/main/assets/genres.tsv"); org.junit.Assume.assumeTrue(f.exists()); val lib = Library(shipped); lib.load(); val g = Genres(File("build/none.tsv")) { f.inputStream() }; lib.genres = g
        val l = lib.state.titles.filter { it.cat != "tutorial" && it.cat != "wrestling" }; var t = System.nanoTime(); val j = lib.genres(); println("genres ${(System.nanoTime() - t) / 1000000} ms, asked ${l.count { g.of(it) != null } * 100 / l.size} %, with a genre ${l.count { g.full(it) != 0 } * 100 / l.size} %"); println(j.take(1500))
        t = System.nanoTime(); lib.genres(); val x = lib.list("", "", "recent", 0, Library.Filter(genre = 27)); println("horror ${(System.nanoTime() - t) / 1000000} ms ${x.take(80)}")
        File("build/genres.json").writeText(j); File("build/genre-list.json").writeText(x)
    }

    @Test fun names() {
        assertEquals(listOf("a 2", "a 10", "b"), listOf("b", "a 10", "a 2").sortedWith { a, b -> Parse.natural(a, b) })
        assertEquals("spider man and friends", norm("Spider-Man & Friends"))
        assertThrows(java.io.IOException::class.java) { Json.remotes("<html>".reader()) }
        assertThrows(java.io.IOException::class.java) { Json.remotes("{\"search\":[{\"href\":\"/a\"".reader()) }
        assertEquals("/é\"b", Json.remotes("{\"search\":[{\"href\":\"\\/\\u00e9\\\"b\",\"time\":5,\"size\":null}]}".reader())[0].href)
    }

    /** A folder is made first and its video arrives later: only the date of the film's own folder changes then. */
    @Test fun videoThatArrivesLater() {
        val s = java.net.ServerSocket(0); val now = System.currentTimeMillis(); val y = "/M/Hindi%20Movies/%282026%29/"; var late = false
        fun e(href: String, time: Long) = "{\"href\":\"$href\",\"time\":$time,\"size\":900000000}"
        kotlin.concurrent.thread(isDaemon = true) { try { while (true) s.accept().use { c ->
            val i = c.getInputStream(); val head = StringBuilder(); while (!head.endsWith("\r\n\r\n")) head.append(i.read().toChar()); val n = Regex("(?i)content-length: (\\d+)").find(head)!!.groupValues[1].toInt(); val q = String(ByteArray(n) { i.read().toByte() })
            val files = listOf(e(y + "Old%20Film%20%282026%29%20720p/a.mkv", now - 90_000_000)) + if (late) listOf(e(y + "New%20Film%20%282026%29%20720p/b.mkv", now)) else emptyList()
            val l = when { "search" in q -> files; "%282026%29" in q -> listOf(e(y + "Old%20Film%20%282026%29%20720p/", now - 90_000_000), e(y + "New%20Film%20%282026%29%20720p/", if (late) now else now - 600_000)); "Hindi" in q -> listOf(e(y, now - 600_000)); else -> listOf(e("/M/Hindi%20Movies/", now - 600_000)) }
            val b = "{\"items\":[${l.joinToString(",")}]}"; c.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: ${b.length}\r\nConnection: close\r\n\r\n$b".toByteArray()) } } catch (x: java.io.IOException) { } }
        val d = File("build/tmp-late"); d.deleteRecursively(); val lib = Library(d, listOf(Server("127.0.0.1:${s.localPort}", "/M/")))
        lib.sync(); assertEquals("", lib.error); assertEquals(listOf("Old Film"), lib.state.titles.map { it.title }); assertFalse("nothing new", lib.sync())
        late = true; assertTrue("the video has arrived", lib.sync()); assertEquals(setOf("Old Film", "New Film"), lib.state.byCat["hindi"]!!.map { it.title }.toSet()); assertEquals(1, lib.fresh)
        val l = lib.list("hindi", "", "recent", 0); assertTrue("first in the list", l.indexOf("New Film") in 0 until l.indexOf("Old Film")); s.close()
    }

    @Test fun serverDownKeepsList() {
        val d = File("build/tmp-lib"); d.deleteRecursively()
        val lib = Library(d, listOf(Server("172.16.50.10", "/DHAKA-FLIX-10/NONE/"), Server("127.0.0.1:9", "/X/")))
        lib.sync(); assertTrue(lib.error.isNotEmpty()); assertEquals(0, lib.state.titles.size); assertFalse(lib.syncing)
    }
}
