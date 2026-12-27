package app.porda

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.TimeUnit

/** Against a real Emby server with a few test films on this PC (address in EMBY_TEST); left out where there is none. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28, 34], application = App::class)
class EmbyTest {
    private val at = System.getenv("EMBY_TEST") ?: "127.0.0.1:8096"
    private fun code(url: String, range: String? = null): Pair<Int, ByteArray> { val c = Net.open(url, 8000); if (range != null) c.setRequestProperty("Range", range); return try { Pair(c.responseCode, if (c.responseCode < 400) c.inputStream.use { i -> val b = ByteArray(4000); val n = i.read(b); b.copyOf(maxOf(0, n)) } else ByteArray(0)) } finally { c.disconnect() } }

    @Test fun addresses() {
        assertEquals("http://10.0.0.5:8096/emby", Emby.addresses(" 10.0.0.5:8096/ ").first()); assertTrue("http://10.0.0.5:8096" in Emby.addresses("10.0.0.5")); assertEquals(listOf("https://a.b/emby", "https://a.b"), Emby.addresses("https://a.b/web/index.html#!/home"))
        assertTrue(Emby.addresses("two words").isEmpty()); assertTrue(Emby.addresses("ftp://x").isEmpty()); assertEquals(1080, Emby.res(1920, 800)); assertEquals(0, Emby.res(0, 0)); assertEquals(1766647295000L, Emby.time("2025-12-25T07:21:35.0000000Z"))
        assertEquals(Genres.bit(878) or Genres.bit(18), Emby.genre(listOf("Sci-Fi", "Drama", "Nonsense")))
    }

    @Test fun everything() {
        val found = try { Emby.look(at) } catch (e: Exception) { null }; assumeTrue("no test server", found != null)
        val app = RuntimeEnvironment.getApplication() as App; assertTrue(app.ready.await(60, TimeUnit.SECONDS)); val home = app.library.state.titles.size
        val s = Emby.signIn(found!!, "", "", app.servers.device); assertEquals("Guest", s.user); assertTrue(s.token.isNotEmpty()); assertTrue(Emby(s).count() >= 4)
        try { Emby.signIn(found, "Nobody", "x", app.servers.device); fail("a wrong name must not work") } catch (e: Emby.Problem) { assertTrue(e.message!!.contains("wrong")) }
        try { Emby.look("127.0.0.1:9"); fail() } catch (e: Emby.Problem) { assertTrue(e.message!!, e.message!!.contains("does not answer")) }

        app.servers.put(s); assertTrue(app.useServer(s.id)); assertTrue(app.ready.await(20, TimeUnit.SECONDS)); val l = app.library
        val until = System.currentTimeMillis() + 20000; while ((l.syncing || l.state.titles.isEmpty()) && System.currentTimeMillis() < until) Thread.sleep(100); assertEquals("", l.error)
        assertEquals(listOf("Movies", "TV Shows"), l.state.cats.map { it.label }.sorted()); assertEquals("Zinema test", JSONObject(l.status()).getString("server"))
        val t = l.state.titles.associateBy { it.title }; assertEquals(setOf("Harbour Lights", "Paper Moon Cat", "Quiet River", "Red Lantern"), t.keys); assertEquals(2021, t["Quiet River"]!!.year); assertEquals(1080, t["Quiet River"]!!.res); assertTrue(t["Harbour Lights"]!!.show); assertEquals(5, t["Harbour Lights"]!!.n)
        assertFalse("nothing changed", l.sync())

        // a film: picture, video, a part from the middle, subtitles
        val q = l.detail(t["Quiet River"]!!.id)!!; val v = q.files.single(); assertTrue(v.size > 1_000_000); assertEquals(1, v.subs.size)
        assertEquals(200, code(Servers.url(q.host, q.poster)).first); val part = code(Servers.url(q.host, v.href), "bytes=100000-100999"); assertEquals(206, part.first); assertEquals(1000, part.second.size)
        assertTrue(String(code(Servers.url(q.host, v.subs[0].href)).second).contains("-->")); assertEquals("two versions", setOf(720, 1080), l.detail(t["Red Lantern"]!!.id)!!.files.map { it.res }.toSet())
        val w = l.detail(t["Harbour Lights"]!!.id)!!.files; assertEquals(listOf("Season 1 Episode 1", "Season 1 Episode 2", "Season 1 Episode 3", "Season 2 Episode 1", "Season 2 Episode 2"), w.map { it.label }); assertEquals(listOf("Season 01", "Season 02"), w.map { it.group }.distinct())

        // the pages: lists, search, genres, story, and nothing secret
        val item = l.item(t["Harbour Lights"]!!.id)!!; val all = l.home() + l.list("", "", "recent", 0) + l.search("river", "", 9) + item + l.genres() + app.servers.json(); assertFalse("the pass stays inside", all.contains(s.token)); assertTrue(l.search("river", "", 9).contains("Quiet River"))
        val g = JSONObject(l.list("", "", "title", 0, Library.Filter(genre = 27))); assertEquals(1, g.getInt("total")); val a = JSONObject(app.about.of(t["Quiet River"]!!)); assertEquals(7.4, a.getDouble("rating"), 0.01); assertEquals("Test Director", a.getString("by")); assertEquals("Boatman", a.getJSONArray("cast").getJSONObject(0).getString("as"))
        l.only = setOf("animation"); assertEquals("a child sees only animation", listOf("Paper Moon Cat"), l.shown.titles.map { it.title }); l.only = null

        // Smart download: only for a series, only after an episode that is on the phone, one at a time
        val d = app.downloads; val show = t["Harbour Lights"]!!.id; assertEquals("+1", d.addAll(show, listOf(w[0].id))); app.store.track(show, "m", "1"); assertEquals("not downloaded yet", "", d.smart(show, w[0].id))
        d.find(w[0].id)!!.state = "done"; app.store.track(show, "m", "0"); assertEquals("off", "", d.smart(show, w[0].id)); assertNull(d.find(w[1].id)); app.store.track(show, "m", "1")
        assertEquals("Season 1 Episode 2", d.smart(show, w[0].id)); assertEquals("queued", d.find(w[1].id)!!.state); assertEquals("once", "", d.smart(show, w[0].id)); assertNull(d.find(w[2].id))
        assertEquals("+1", d.addAll(show, listOf(w[4].id))); d.find(w[4].id)!!.state = "done"; assertEquals("the last one", "", d.smart(show, w[4].id))
        assertEquals("+1", d.addAll(q.id, listOf(v.id))); d.find(v.id)!!.state = "done"; assertEquals("a film", "", d.smart(q.id, v.id)); for (x in listOf(w[0], w[1], w[4], v)) d.delete(x.id)

        // a download remembers the server, not the pass
        val kept = Servers.keep(q.host, v.href); assertFalse(kept.contains(s.token)); assertEquals(206, code(Servers.resolve(kept), "bytes=0-9").first)
        val o = JSONObject(app.servers.json()).getJSONArray("servers"); assertEquals(2, o.length()); assertTrue(o.getJSONObject(1).getBoolean("on")); assertTrue(o.getJSONObject(1).getBoolean("now"))
        // the pass ran out: a guest gets a new one without being asked
        val old = Source(s.id, s.name, s.kind, s.url, s.user, s.uid, "wrong", s.save, s.open); var fresh: Source? = null; assertTrue(Emby(old).also { it.renewed = { x -> fresh = x } }.count() >= 4); assertTrue(fresh!!.token.length > 10)
        assertTrue(Servers(File(app.filesDir, "servers.json")).current.id == s.id)

        assertTrue(app.removeServer(s.id)); assertTrue(app.ready.await(60, TimeUnit.SECONDS)); assertEquals("back home", home, app.library.state.titles.size); assertFalse(File(app.filesDir, "library-" + s.id).exists())
    }
}
