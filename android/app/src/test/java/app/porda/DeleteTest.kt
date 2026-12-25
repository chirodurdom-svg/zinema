package app.porda

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/** Deleting a download has to give its space back. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = App::class)
class DeleteTest {
    /** The app tidies up by itself when it starts; files made before that is over would look forgotten to it. */
    @org.junit.Before fun quiet() { (RuntimeEnvironment.getApplication() as App).downloads; Thread.getAllStackTraces().keys.filter { it.name == "tidy" }.forEach { it.join(10_000) } }
    @Test fun brokenListKeepsFilms() {
        val app = RuntimeEnvironment.getApplication() as App; val film = File(app.downloads.places.phone, "film.mkv").apply { writeBytes(ByteArray(1000)); setLastModified(System.currentTimeMillis() - 3_600_000) }
        File(app.filesDir, "downloads.json").writeText("[{\"id\":\"a\",\"tit"); Downloads(app).tidy(); assertTrue("film stays", film.exists())
    }
    @Test fun afterWatching() {
        val app = RuntimeEnvironment.getApplication() as App; val dir = app.downloads.places.phone; val hour = 3_600_000L
        val l = JSONArray(); for (id in listOf("a", "b", "c")) { File(dir, "$id.mkv").writeBytes(ByteArray(1000)); l.put(JSONObject().put("id", id).put("title", "t").put("name", id).put("label", "").put("url", "http://127.0.0.1:9/x").put("file", "$id.mkv").put("size", 1000).put("got", 1000).put("state", "done")) }
        File(app.filesDir, "downloads.json").writeText(l.toString())
        val d = Downloads(app); val now = System.currentTimeMillis(); fun left() = listOf("a", "b", "c").filter { File(dir, "$it.mkv").exists() }.joinToString("")
        val jobs = app.getSystemService(android.content.Context.JOB_SCHEDULER_SERVICE) as android.app.job.JobScheduler
        assertEquals("off at first", "0", app.settings["autodelete"]); d.watched("a"); d.expire(now + 1000 * hour); assertEquals("abc", left())
        app.settings["autodelete"] = "1"; d.expire(now + 1000 * hour); assertEquals("seen before it was on", "abc", left())
        app.settings["deleteafter"] = "6"; d.watched("a"); d.expire(now + 5 * hour); assertEquals("abc", left()); assertTrue("comes back for it", jobs.allPendingJobs.any { it.id == 8 })
        assertTrue("kept over a restart", Downloads(app).find("a")!!.watched >= now)
        d.opened("a"); d.expire(now + 7 * hour); assertEquals("open in the player", "abc", left()); d.playing = ""; d.expire(now + 7 * hour); assertEquals("bc", left())
        assertFalse("nothing left to wait for", jobs.allPendingJobs.any { it.id == 8 })
        app.settings["autodelete"] = "0"; d.expire(); app.settings["autodelete"] = "1"
        d.watched("b"); app.settings["autodelete"] = "0"; d.expire(now + 99 * hour); app.settings["autodelete"] = "1"; d.expire(now + 99 * hour); assertEquals("switched off forgets", "bc", left())
        app.settings["deleteafter"] = "0"; d.watched("b"); d.expire(); assertEquals("instantly", "c", left())
    }
    @Test fun nothingStaysBehind() {
        val app = RuntimeEnvironment.getApplication() as App; val dir = app.downloads.places.phone
        fun file(n: String, age: Long = 0) = File(dir, n).apply { writeBytes(ByteArray(50_000)); setLastModified(System.currentTimeMillis() - age) }
        val done = file("a.mkv"); val half = file("b.mkv"); val kept = file("c.mkv", 3_600_000); val lost = file("lost.mkv", 3_600_000)
        val l = JSONArray(); for ((id, f, st) in listOf(Triple("a", done, "done"), Triple("b", half, "paused"), Triple("c", kept, "done"))) l.put(JSONObject().put("id", id).put("title", "t").put("name", id).put("label", "").put("url", "http://127.0.0.1:9/x").put("file", f.name).put("size", 50_000).put("got", 50_000).put("state", st))
        File(app.filesDir, "downloads.json").writeText(l.toString()); File(app.filesDir, "parts").mkdirs(); val note = File(app.filesDir, "parts/b").apply { writeText("x") }; val old = File(app.filesDir, "parts/zzz").apply { writeText("x") }
        val d = Downloads(app)
        d.delete("a"); d.delete("b"); d.tidy()
        assertFalse("finished file", done.exists()); assertFalse("half file", half.exists()); assertFalse("its note", note.exists()); assertFalse("forgotten file", lost.exists()); assertFalse("forgotten note", old.exists())
        assertTrue("another download stays", kept.exists()); assertEquals(1, JSONArray(d.list()).length()); assertEquals(1, JSONArray(File(app.filesDir, "downloads.json").readText()).length())
        assertTrue(app.downloads.places.delete(File(dir, "never.mkv").path))
    }
}
