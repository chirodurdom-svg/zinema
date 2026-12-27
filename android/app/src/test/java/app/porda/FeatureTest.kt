package app.porda

import android.content.Intent
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.Calendar
import java.util.concurrent.TimeUnit

/** Profiles, kids mode, filters, backup and the timetable, on an old and a new Android. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28, 34], application = App::class)
class FeatureTest {
    private lateinit var app: App
    private fun t(id: String, cat: String, year: Int, res: Int = 720, cam: Boolean = false, audio: String = "", show: Boolean = false, end: Int = 0) = Title(id, cat, "h", "Film $id", year, end, 0, show, "", res, cam, audio, year * 1000L, "p.jpg", 1, 1, "/r/$id/")
    private fun shelf(cat: String, vararg l: Title) = Shelf(cat, Category(cat, cat, "Movies", 0), "h", "/r/", "/r/", "x", 1L, l.toList())
    private fun ids(json: String) = JSONObject(json).getJSONArray("items").let { a -> List(a.length()) { a.getJSONObject(it).getString("id") } }

    @Before fun start() {
        app = RuntimeEnvironment.getApplication() as App; assertTrue(app.ready.await(60, TimeUnit.SECONDS))
        val f = Library::class.java.declaredFields.first { it.name == "state" }.apply { isAccessible = true }
        f.set(app.library, Library.State(linkedMapOf("hindi" to shelf("hindi", t("a", "hindi", 2024, 1080, audio = "Dual Audio"), t("b", "hindi", 2019, cam = true), t("c", "hindi", 1994, 1080)), "animation" to shelf("animation", t("k", "animation", 2015, 1080)), "anime" to shelf("anime", t("n", "anime", 2016, show = true, end = 2020)))))
    }

    @Test fun newVersionMessage() {
        val s = java.net.ServerSocket(0); var code = 9999; val part = "{\"file\":\"Z.apk\",\"size\":5,\"sha256\":\"x\"}"
        kotlin.concurrent.thread(isDaemon = true) { try { while (true) s.accept().use { c -> val r = c.getInputStream().bufferedReader(); while (!r.readLine().isNullOrEmpty()) { }; val b = "{\"code\":$code,\"name\":\"$code\",\"arm64\":$part,\"arm\":$part}"; c.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: ${b.length}\r\nConnection: close\r\n\r\n$b".toByteArray()) } } catch (e: java.io.IOException) { } }
        /** The app is opened. @return whether the page may show the message */
        fun open(): Pair<Updates, Boolean> { val u = Updates(app); Updates::class.java.getDeclaredField("home").apply { isAccessible = true }.set(u, "http://127.0.0.1:${s.localPort}/"); val told = java.util.concurrent.CountDownLatch(1); u.found = { told.countDown() }; u.auto(); told.await(3, TimeUnit.SECONDS); return Pair(u, JSONObject(u.json()).optBoolean("ask")) }
        assertTrue("first time", open().second); val (u, again) = open(); assertTrue("again when the app opens, although it just looked", again)
        u.skip(); assertFalse("the cross", JSONObject(u.json()).getBoolean("ask")); assertFalse("stays away", open().second); assertEquals("Settings still has it", "available", JSONObject(open().first.json()).getString("state"))
        code = 10000; assertTrue("the next version is offered", open().second)
        app.settings["autoupdate"] = "0"; assertFalse("switched off", open().second); s.close()
    }
    @Test fun genres() {
        val l = app.library; val f = java.io.File(app.filesDir, "g.tsv").apply { delete() }; val a = Genres.bit(28); val c = Genres.bit(35)
        l.genres = Genres(f) { "filma|2024\t${(a or c).toString(36)}\nfilmc|1994\t${a.toString(36)}\nfilmn|2016s\t${c.toString(36)}\n".byteInputStream() }; l.learned()
        fun of(g: Int, k: String = "", h: Boolean = false) = ids(l.list("", "", "title", 0, Library.Filter(genre = g, kind = k, hide = h))).toSet()
        assertEquals(setOf("a", "c"), of(28)); assertEquals(setOf("a", "n"), of(35)); assertEquals("series only", setOf("n"), of(35, "show")); assertEquals("films only", setOf("a"), of(35, "movie")); assertEquals("its section says so", setOf("k"), of(16)); assertEquals(emptySet<String>(), of(27))
        assertEquals("searching inside a genre", listOf("a"), ids(l.search("film", "", 9, Library.Filter(genre = 28, year = "2024"))))
        val asked = ArrayList<String>(); assertEquals(2, l.genres!!.fill(l.state.titles, 40) { asked.add(it.id); if (it.id == "b") Genres.bit(27) else 0 }); assertEquals("only what is not known", setOf("b", "k"), asked.toSet()); l.learned(); assertEquals(setOf("b"), of(27))
        l.genres = Genres(f); l.learned(); assertEquals("kept on the phone", setOf("b"), of(27)); assertEquals("not asked twice", 3, l.genres!!.fill(l.state.titles, 40) { 0 })
        assertEquals("no internet", 0, Genres(java.io.File(app.filesDir, "g2.tsv")).fill(l.state.titles, 40) { throw java.io.IOException() })
        assertEquals("two in one", Genres.bit(878) or Genres.bit(14), Genres.mask(listOf(10765))); assertEquals(20, Genres.ALL.size)
        val kid = JSONObject(l.genres()); assertTrue(kid.has("genres")); assertTrue(kid.has("more"))
    }
    @Test fun backAtHomeAsksTwice() {
        val m = Robolectric.buildActivity(MainActivity::class.java).setup().get(); shadowOf(Looper.getMainLooper()).idle()
        val ask = MainActivity::class.java.getDeclaredMethod("askToLeave").apply { isAccessible = true }
        ask.invoke(m); assertFalse("one press stays", m.isFinishing); assertEquals("Press back again to exit", org.robolectric.shadows.ShadowToast.getTextOfLatestToast())
        shadowOf(Looper.getMainLooper()).idleFor(3, TimeUnit.SECONDS); ask.invoke(m); assertFalse("too long after", m.isFinishing)
        ask.invoke(m); assertTrue("twice in a row leaves", m.isFinishing)
    }
    @Test fun smartDownloadIsChosenForEachSeries() {
        val st = app.store; assertFalse(st.anySmart()); st.track("a", "m", "1"); st.track("b", "m", "0"); st.track("c", "a", "Hindi")
        assertTrue(st.smart("a")); assertFalse("only the one chosen", st.smart("b")); assertFalse(st.smart("c")); assertTrue(st.anySmart())
        st.track("b", "m", "1"); st.smartOff(); assertFalse(st.smart("a")); assertFalse(st.smart("b")); assertFalse(st.anySmart()); assertEquals("asked before", "0", st.track("a", "m")); assertEquals("Hindi", st.track("c", "a"))
    }
    @Test fun cleanVoiceStrength() {
        assertEquals("as it was", 5f, PlayerActivity.band(1000f, 60), 0.01f); assertEquals(-12f, PlayerActivity.band(60f, 60), 0.01f)
        for (l in 20..100 step 10) { assertTrue("more voice", PlayerActivity.band(1000f, l) > PlayerActivity.band(1000f, l - 10)); assertTrue("less rumble", PlayerActivity.band(60f, l) < PlayerActivity.band(60f, l - 10)); for (f in listOf(31f, 62f, 125f, 250f, 1000f, 8000f, 16000f)) assertTrue(PlayerActivity.band(f, l) in -20f..20f) }
        assertEquals("60", app.settings["voicelevel"])
    }
    @Test fun tenBitsNeedARightChip() {
        fun deep(c: String, p: Int, hevc: Boolean, avc: Boolean) = PlayerActivity.tooDeep(c, p, hevc, avc)
        assertTrue("ten-bit HEVC, old chip", deep("hevc", 2, false, false)); assertFalse("ten-bit HEVC, good chip", deep("hevc", 2, true, false)); assertTrue(deep("HEVC", 4, false, true)); assertFalse("ordinary HEVC", deep("hevc", 1, false, false))
        assertTrue("ten-bit H.264", deep("h264", 110, true, false)); assertFalse("ordinary H.264", deep("h264", 100, false, false)); assertFalse("unknown", deep("hevc", -1, false, false)); assertFalse(deep("mp4v", 2, false, false))
    }
    @Test fun filters() {
        val l = app.library; fun f(y: String = "", r: Int = 0, d: Boolean = false, nc: Boolean = false, h: Boolean = false) = ids(l.list("hindi", "", "title", 0, Library.Filter(y, r, d, nc, h))).toSet()
        assertEquals(setOf("a", "b", "c"), f()); assertEquals(setOf("a"), f(y = "2024")); assertEquals(setOf("c"), f(y = "1990s")); assertEquals(setOf("a", "c"), f(r = 1080)); assertEquals(setOf("a"), f(d = true)); assertEquals(setOf("a", "c"), f(nc = true))
        app.store.put("watched", "[\"a\"]"); l.played(); assertEquals(setOf("b", "c"), f(h = true)); assertTrue(l.cards(listOf("a")).contains("\"seen\":true"))
        assertEquals(listOf("n"), ids(l.list("anime", "", "title", 0, Library.Filter("2018"))))   // a series that ran in that year
        repeat(20) { assertTrue(JSONObject(l.random("", Library.Filter())).getString("id") in setOf("c", "k")) }   // not seen, not CAM, no series
        app.settings["hidewatched"] = "1"; l.played(); assertFalse(l.home().contains("\"id\":\"a\"")); assertTrue(ids(l.search("film a", "", 9)).contains("a"))
    }
    @Test fun kidsProfile() {
        val p = app.profiles; assertEquals("no PIN yet", "", p.add(true)); assertEquals("", p.setPin("", "1234")); assertNotEquals("", p.setPin("9999", "5678")); assertNotEquals("", p.setPin("1234", "12"))
        app.settings["name"] = "Owner"; app.store.put("list", "[\"a\"]"); val kid = p.add(true); assertTrue(kid.isNotEmpty()); app.settings.forPerson(kid, "name", "Kid")
        assertTrue(p.switch(kid, "")); assertEquals("Kid", app.settings["name"]); assertEquals("[]", JSONObject(app.store.state()).getJSONArray("list").toString())
        assertEquals(1, app.library.shown.titles.size); assertNull("a direct address stays closed too", app.library.item("a")); assertTrue(ids(app.library.search("film", "", 9)) == listOf("k")); assertFalse(app.library.home().contains("\"id\":\"a\""))
        assertFalse(p.switch(Profiles.MAIN, "")); assertFalse(p.switch(Profiles.MAIN, "0000")); assertEquals("", p.add(false)); assertTrue(p.switch(Profiles.MAIN, "1234"))
        assertEquals("Owner", app.settings["name"]); assertEquals(5, app.library.shown.titles.size); assertEquals(listOf("a"), app.store.list("list"))
        app.settings["kidsanime"] = "1"; assertTrue(p.switch(kid, "")); assertEquals(2, app.library.shown.titles.size)
        repeat(5) { assertFalse(p.right("0000")) }; assertFalse("waits after five wrong tries", p.right("1234"))
    }
    @Test fun backupComesBack() {
        val p = app.profiles; val x = p.add(false); app.settings.forPerson(x, "name", "Sister"); app.settings["tmdb"] = "abcdefghijabcdefghij12"; app.settings["skip"] = "30"
        app.store.put("list", "[\"a\",\"b\"]"); app.store.save("a", "f1", null, 600, 6000); app.store.track("a", "a", "Hindi"); val text = Backup(app).write(); assertFalse("the key stays private", text.contains("abcdefghij"))
        app.store.clear(); app.store.put("list", "[]"); p.remove(x); app.settings["skip"] = "5"
        assertEquals(0, Backup(app).read("{}")); assertEquals(0, Backup(app).read("nonsense")); assertEquals(2, Backup(app).read(text))
        assertEquals(listOf("a", "b"), app.store.list("list")); assertEquals(600, app.store.position("f1")); assertEquals("Hindi", app.store.track("a", "a")); assertEquals("30", app.settings["skip"]); assertEquals("Sister", app.settings.of(x, "name"))
    }
    @Test fun suggestionsFollowTaste() {
        val l = app.library; val f = Library.State::class.java; assertNotNull(f)
        val many = (1..30).map { t("h$it", "hindi", 1990 + it, 1080) } + (1..30).map { t("e$it", "english", 1990 + it, 1080) }
        Library::class.java.getDeclaredField("state").apply { isAccessible = true }.set(l, Library.State(linkedMapOf("hindi" to shelf("hindi", *many.filter { it.cat == "hindi" }.toTypedArray()), "english" to shelf("english", *many.filter { it.cat == "english" }.toTypedArray()))))
        val seen = listOf("h20", "h21", "h22"); fun id(r: List<String>, sim: (Title) -> List<Pair<String, Int>> = { emptyList() }) = JSONObject(l.random("", Library.Filter(), r, sim)).getString("id")
        repeat(40) { val x = id(seen); assertTrue(x, x.startsWith("h")); assertFalse(x in seen); assertTrue(kotlin.math.abs(x.drop(1).toInt() - 21) <= 7) }
        repeat(10) { assertEquals("what TMDB suggests comes first", "e5", id(seen) { listOf("Film E5" to 1995, "Unknown" to 2000) }) }
        assertTrue("a new user gets anything good", (1..60).map { id(emptyList()) }.map { it[0] }.toSet().size == 2)
    }
    @Test fun episodeNames() {
        val c = Category("tv", "TV", "Series", 1)
        fun names(show: String, vararg f: String, cat: Category = c) = Parse.build(cat, "h", "/r/", f.map { Remote("/r/" + it.split("/").joinToString("/") { p -> java.net.URLEncoder.encode(p, "UTF-8").replace("+", "%20") }, 1, 5_000_000_00) }, true).first { it.title == show }.files.map { it.label }
        assertEquals(listOf("Season 1 Episode 1", "Season 1 Episode 2"), names("Zoo", "Zoo (TV Series 2015) 720p/Season 1/Zoo.S01E01.720p.mkv", "Zoo (TV Series 2015) 720p/Season 1/Zoo.S01E02.720p.mkv"))
        assertEquals(listOf("Season 2 Episode 7-8"), names("Zoo", "Zoo (TV Series 2015)/Season 2/Zoo.S02E07E08.720p.mkv")); assertEquals(listOf("Season 1 Episode 3"), names("ZX", "ZX (TV 2014)/Season 1/[HorribleSubs] ZX - 03 [720p].mkv"))
        assertEquals(listOf("WWE SmackDown 2026 01 02", "WWE SmackDown 2026 01 09").map { it.removePrefix("WWE SmackDown ") }, names("WWE SmackDown", "WWE SmackDown (2026)/WWE.SmackDown.2026.01.02.mkv", "WWE SmackDown (2026)/WWE.SmackDown.2026.01.09.mkv", cat = Category("wrestling", "W", "More", 1)))
        assertEquals("Season 1 Episode 1 (Hindi Dubbed)", Parse.full("Season 1 (Hindi Dubbed)", "Season 1 Episode 1")); assertEquals("Extras, Trailer", Parse.full("Extras", "Trailer"))
    }
    @Test fun nightAndEpisodes() {
        fun at(h: Int, m: Int = 0) = Calendar.getInstance().also { c -> c.set(2026, 0, 10, h, m, 0) }
        val d = app.downloads
        assertTrue(d.due(at(15))); app.settings["night"] = "1"; assertFalse(d.due(at(15))); assertTrue(d.due(at(1))); assertTrue(d.due(at(6, 59))); assertFalse(d.due(at(7)))
        assertEquals(2.0, d.untilNight(at(23)) / 3_600_000.0, 0.01); assertEquals(17.5, d.untilNight(at(7, 30)) / 3_600_000.0, 0.01)
        assertEquals(emptyList<String>(), Episodes.fresh(null, listOf("1", "2"))); assertEquals(listOf("3"), Episodes.fresh(setOf("1", "2"), listOf("1", "2", "3")))
    }
    @Test fun oneFilmAtATime() {
        val app = org.robolectric.RuntimeEnvironment.getApplication() as App
        assertEquals("the small window button is there from the start", "1", Settings.PLAYER["bpip"])
        fun start() = Robolectric.buildActivity(PlayerActivity::class.java, PlayerActivity.stream(app, "none", "none")).setup()
        val a = start(); assertFalse(a.get().isFinishing); val b = start()
        assertTrue("the floating one makes way", a.get().isFinishing); assertFalse(b.get().isFinishing)
        a.pause().stop().destroy(); b.pause().stop().destroy()
    }

    @Test fun screensOpen() {
        val m = Robolectric.buildActivity(MainActivity::class.java).setup(); shadowOf(Looper.getMainLooper()).idle(); m.pause().stop().restart().start().resume(); m.newIntent(Intent().putExtra("page", "/t/abcdefghijk")); m.newIntent(Intent().putExtra("page", "javascript:alert(1)")); m.pause().stop().destroy()
        val p = Robolectric.buildActivity(PlayerActivity::class.java, PlayerActivity.stream(app, "none", "none")).setup(); Thread.sleep(300); shadowOf(Looper.getMainLooper()).idle()
        for (k in listOf(android.view.KeyEvent.KEYCODE_DPAD_CENTER, android.view.KeyEvent.KEYCODE_DPAD_LEFT, android.view.KeyEvent.KEYCODE_SPACE)) p.get().dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, k))
        val open = PlayerActivity::class.java.getDeclaredMethod("open", String::class.java).apply { isAccessible = true }; for (w in listOf("audio", "subs", "more", "sleep", "eps")) open.invoke(p.get(), w)
        PlayerActivity::class.java.getDeclaredMethod("sleepIn", Int::class.java).apply { isAccessible = true }.invoke(p.get(), 15); shadowOf(Looper.getMainLooper()).idleFor(16, TimeUnit.MINUTES); p.pause().stop().destroy()
    }
    @Test fun filmInformation() {
        val s = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0); val asked = ArrayList<String>(); var code = 200
        s.createContext("/") { x -> val u = x.requestURI.toString(); asked.add(u); val b = (if (code != 200) "{}" else if (u.startsWith("/search")) """{"results":[{"id":1,"title":"Film a two","release_date":"2010-01-01"},{"id":7,"title":"Film A","release_date":"2024-05-01"}]}""" else if (u.startsWith("/movie/7")) """{"vote_average":7.84,"vote_count":120,"overview":"A story","runtime":125,"genres":[{"name":"Drama"}],"credits":{"cast":[{"name":"X Y","character":"Z"}],"crew":[{"job":"Director","name":"D"}]}}""" else "{}").toByteArray(); x.sendResponseHeaders(code, b.size.toLong()); x.responseBody.use { it.write(b) } }
        s.start()
        try {
            var key = ""; val dir = java.io.File(app.cacheDir, "about-test"); val a = About(dir, { key }, "http://127.0.0.1:${s.address.port}"); val film = app.library.state.byId["a"]!!
            assertEquals("{}", a.of(film)); assertTrue("no key, no question", asked.isEmpty()); key = "0123456789abcdef0123456789abcdef"
            val o = JSONObject(a.of(film)); assertEquals(7.8, o.getDouble("rating"), 0.001); assertEquals("D", o.getString("by")); assertEquals(1, o.getJSONArray("cast").length()); val n = asked.size; a.of(film); assertEquals("kept", n, asked.size)
            assertEquals("a namesake is not taken", "{}", a.of(app.library.state.byId["c"]!!)); assertEquals("", a.test()); code = 401; assertTrue(a.test().contains("does not know")); code = 500; assertTrue(a.test().contains("cannot be reached")); assertEquals("{}", a.of(app.library.state.byId["b"]!!))
        } finally { s.stop(0) }
    }
}
