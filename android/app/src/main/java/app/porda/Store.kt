package app.porda

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** What one person watched, marked and searched, in one small file for each profile. */
class Store(private val dir: File, profile: String = Profiles.MAIN) {
    private companion object { val MAPS = listOf("progress", "eps", "at", "plays", "tracks"); val LISTS = listOf("list", "watched", "searches") }
    private var file = path(profile)
    private var j = read(file)

    private fun path(p: String) = File(dir, if (p == Profiles.MAIN) "progress.json" else "progress-$p.json")
    private fun read(f: File): JSONObject = (try { JSONObject(f.readText()) } catch (e: Exception) { JSONObject() }).also { o ->
        for (k in MAPS) if (o.optJSONObject(k) == null) o.put(k, JSONObject()); for (k in LISTS) if (o.optJSONArray(k) == null) o.put(k, JSONArray())
    }
    @Synchronized fun use(profile: String) { file = path(profile); j = read(file) }
    fun drop(profile: String) { path(profile).delete() }
    private fun strings(a: JSONArray?) = if (a == null) emptyList() else List(a.length()) { a.optString(it) }

    @Synchronized fun state(): String = JSONObject().also { o -> for (k in listOf("progress", "eps", "at") + LISTS) o.put(k, j.get(k)) }.toString()
    /** The lists belong to the pages; they send the whole new one. */
    @Synchronized fun put(key: String, value: String) { if (key in LISTS) try { val a = JSONArray(value); j.put(key, JSONArray(strings(a).distinct().take(if (key == "searches") 12 else 2000))); write() } catch (e: Exception) { } }
    @Synchronized fun list(key: String): List<String> = strings(j.optJSONArray(key))
    /** Marked by hand, or seen to the end. */
    @Synchronized fun watched(): Set<String> { val s = HashSet(list("watched")); val p = j.getJSONObject("progress"); for (k in p.keys()) if (p.optJSONObject(k)?.optBoolean("done") == true) s.add(k); return s }
    /** What was watched, newest first. */
    @Synchronized fun recent(): List<String> { val p = j.getJSONObject("progress"); return p.keys().asSequence().toList().sortedByDescending { p.optJSONObject(it)?.optLong("at") ?: 0 } + list("watched").filter { !p.has(it) } }
    /** The watchlist of another profile, without switching to it. */
    fun listOf(profile: String): List<String> = strings(read(path(profile)).optJSONArray("list"))

    @Synchronized fun lastFile(title: String): String = j.getJSONObject("progress").optJSONObject(title)?.optString("f") ?: ""
    @Synchronized fun isDone(title: String): Boolean = j.getJSONObject("progress").optJSONObject(title)?.optBoolean("done") ?: false
    @Synchronized fun position(file: String): Int = j.getJSONObject("at").optInt(file, 0)
    @Synchronized fun plays(title: String): List<Long> = j.getJSONObject("plays").optJSONArray(title)?.let { a -> List(a.length()) { a.optLong(it) } } ?: emptyList()

    /** Audio ("a") or subtitles ("s") chosen for this film or series. Null: nothing chosen here yet; "" for subtitles means off. */
    @Synchronized fun track(title: String, kind: String): String? = j.getJSONObject("tracks").optJSONObject(title)?.let { if (it.has(kind)) it.optString(kind) else null }
    @Synchronized fun track(title: String, kind: String, name: String) { val t = j.getJSONObject("tracks"); t.put(title, (t.optJSONObject(title) ?: JSONObject()).put(kind, name)); write() }

    /** Smart download is chosen series by series; Settings can only switch all of them off. */
    fun smart(title: String) = track(title, "m") == "1"
    @Synchronized fun anySmart(): Boolean { val t = j.getJSONObject("tracks"); return t.keys().asSequence().any { t.optJSONObject(it)?.optString("m") == "1" } }
    @Synchronized fun smartOff() { val t = j.getJSONObject("tracks"); for (k in t.keys()) t.optJSONObject(k)?.let { if (it.has("m")) it.put("m", "0") }; write() }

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
    @Synchronized fun clear() { for (k in listOf("progress", "eps", "at", "plays")) j.put(k, JSONObject()); j.put("watched", JSONArray()); j.put("searches", JSONArray()); write() }
    @Synchronized fun forget(title: String) { j.getJSONObject("progress").remove(title); write() }
    @Synchronized private fun write() { save(file, j) }
    private fun save(f: File, o: JSONObject) { try { val t = File(f.path + ".tmp"); t.writeText(o.toString()); if (!t.renameTo(f)) { f.delete(); t.renameTo(f) } } catch (e: java.io.IOException) { } }

    @Synchronized fun export(profile: String): JSONObject = if (path(profile) == file) JSONObject(j.toString()) else read(path(profile))
    /** Checked piece by piece, so a damaged backup cannot break the app. */
    @Synchronized fun import(profile: String, o: JSONObject) {
        val clean = JSONObject(); for (k in MAPS) clean.put(k, o.optJSONObject(k) ?: JSONObject()); for (k in LISTS) clean.put(k, JSONArray(strings(o.optJSONArray(k)).take(2000)))
        save(path(profile), clean); if (path(profile) == file) j = read(file)
    }
}
