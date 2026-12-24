package app.porda

import org.junit.Assert.*
import org.junit.Test
import java.io.File

/** Runs the app's library against the real media servers and against the website's own list. */
class LibraryTest {
    private val snapshot = File("src/main/assets/library")

    @Test fun syncAndCompare() {
        val lib = Library(snapshot); var t = System.currentTimeMillis()
        snapshot.deleteRecursively(); lib.sync()
        println("full sync ${lib.state.titles.size} titles ${System.currentTimeMillis() - t} ms, error='${lib.error}'"); assertEquals("", lib.error)
        t = System.currentTimeMillis(); lib.sync(); println("second sync ${System.currentTimeMillis() - t} ms, new ${lib.fresh}")
        val again = Library(snapshot); t = System.currentTimeMillis(); again.load(); println("load ${System.currentTimeMillis() - t} ms, ${snapshot.listFiles()!!.sumOf { it.length() } / 1000} kB")
        assertEquals(lib.state.titles.size, again.state.titles.size)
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

    @Test fun names() {
        assertEquals(listOf("a 2", "a 10", "b"), listOf("b", "a 10", "a 2").sortedWith { a, b -> Parse.natural(a, b) })
        assertEquals("spider man and friends", norm("Spider-Man & Friends"))
        assertThrows(java.io.IOException::class.java) { Json.remotes("<html>".reader()) }
        assertThrows(java.io.IOException::class.java) { Json.remotes("{\"search\":[{\"href\":\"/a\"".reader()) }
        assertEquals("/é\"b", Json.remotes("{\"search\":[{\"href\":\"\\/\\u00e9\\\"b\",\"time\":5,\"size\":null}]}".reader())[0].href)
    }

    @Test fun serverDownKeepsList() {
        val d = File("build/tmp-lib"); d.deleteRecursively()
        val lib = Library(d, listOf(Server("172.16.50.10", "/DHAKA-FLIX-10/NONE/"), Server("127.0.0.1:9", "/X/")))
        lib.sync(); assertTrue(lib.error.isNotEmpty()); assertEquals(0, lib.state.titles.size); assertFalse(lib.syncing)
    }
}
