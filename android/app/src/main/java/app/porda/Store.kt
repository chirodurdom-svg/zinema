package app.porda

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Where each film was left, kept in one small file on the phone. */
class Store(private val file: File) {
    private val j: JSONObject = try { JSONObject(file.readText()) } catch (e: Exception) { JSONObject() }
    init { for (k in listOf("progress", "eps", "at", "plays")) if (j.optJSONObject(k) == null) j.put(k, JSONObject()) }

    @Synchronized fun state(): String = JSONObject().put("progress", j.getJSONObject("progress")).put("eps", j.getJSONObject("eps")).put("at", j.getJSONObject("at")).toString()
    @Synchronized fun lastFile(title: String): String = j.getJSONObject("progress").optJSONObject(title)?.optString("f") ?: ""
    @Synchronized fun isDone(title: String): Boolean = j.getJSONObject("progress").optJSONObject(title)?.optBoolean("done") ?: false
    @Synchronized fun position(file: String): Int = j.getJSONObject("at").optInt(file, 0)
    @Synchronized fun plays(title: String): List<Long> = j.getJSONObject("plays").optJSONArray(title)?.let { a -> List(a.length()) { a.optLong(it) } } ?: emptyList()

    @Synchronized fun played(title: String) {
        val now = System.currentTimeMillis(); val l = plays(title).filter { now - it < 60L * 86_400_000 }
        if (l.isNotEmpty() && now - l.last() < 3_600_000) return
        j.getJSONObject("plays").put(title, JSONArray(l + now)); write()
    }

    @Synchronized fun save(title: String, id: String, next: String?, seconds: Int, length: Int) {
        if (length <= 0 || seconds < 3) return
        val end = seconds > length * 0.95; val p = JSONObject().put("d", length).put("at", System.currentTimeMillis())
        if (end && next != null) p.put("f", next).put("t", 0) else { p.put("f", id).put("t", seconds); if (end) p.put("done", true) }
        j.getJSONObject("progress").put(title, p)
        j.getJSONObject("eps").put(id, minOf(100, seconds * 100 / length))
        if (end) j.getJSONObject("at").remove(id) else j.getJSONObject("at").put(id, seconds)
        write()
    }
    @Synchronized fun clear() { for (k in listOf("progress", "eps", "at", "plays")) j.put(k, JSONObject()); write() }
    @Synchronized fun forget(title: String) { j.getJSONObject("progress").remove(title); write() }
    private fun write() { try { val t = File(file.path + ".tmp"); t.writeText(j.toString()); if (!t.renameTo(file)) { file.delete(); t.renameTo(file) } } catch (e: java.io.IOException) { } }
}
