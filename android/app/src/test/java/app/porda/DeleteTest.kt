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
