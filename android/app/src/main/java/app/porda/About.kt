package app.porda

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.URLEncoder

/** Rating, story and cast from themoviedb.org, with the key the owner put in Settings. Without a key, or when the site cannot be reached, the title page simply goes without. */
class About(private val dir: File, private val key: () -> String, private val base: String = "https://api.themoviedb.org/3", private val emby: () -> Emby? = { null }) {
    private fun ask(path: String): JSONObject {
        val k = key().trim(); val token = k.length > 40   // the long one is a read access token, the short one an API key
        val c = Net.open(base + path + if (token) "" else (if (path.contains('?')) "&" else "?") + "api_key=" + URLEncoder.encode(k, "UTF-8"), 9000)
        try {
            c.setRequestProperty("Accept", "application/json"); if (token) c.setRequestProperty("Authorization", "Bearer $k")
            when (val n = c.responseCode) { 200 -> {}; 401 -> throw IOException("key"); else -> throw IOException("answer $n") }
            return JSONObject(c.inputStream.bufferedReader().use { it.readText() })
        } finally { c.disconnect() }
    }

    /** Tries the key once. @return what is wrong, or empty */
    fun test(): String = try { ask("/configuration"); "" } catch (e: IOException) { if (e.message == "key") "TMDB does not know this key." else "TMDB cannot be reached now. The key is kept and tried again later." } catch (e: Exception) { "TMDB gave an answer that could not be read." }

    fun of(t: Title): String {
        val own = t.host.startsWith("@"); if (key().isBlank() && !own) return "{}"
        val f = File(dir, t.id + ".json"); val age = System.currentTimeMillis() - f.lastModified()
        if (f.exists()) try { val s = f.readText(); val days = if (s.length > 5) 30L else 3L; if (days * 86_400_000L > age) return s } catch (e: IOException) { }
        val out = try { (if (own) emby()?.about(t) else null)?.takeIf { it.length > 5 } ?: if (key().isBlank()) return "{}" else find(t) } catch (e: Exception) { return "{}" }   // not kept: asked again next time
        try { dir.mkdirs(); f.writeText(out); dir.listFiles()?.let { l -> if (l.size > 600) l.sortedBy { it.lastModified() }.take(200).forEach { it.delete() } } } catch (e: IOException) { }
        return out
    }

    /** Names and years of films that people who liked this one also liked. */
    fun similar(t: Title): List<Pair<String, Int>> = try {
        val id = JSONObject(of(t)).optInt("id"); if (id <= 0) emptyList() else {
            val a = ask("/${if (t.show) "tv" else "movie"}/$id/recommendations").optJSONArray("results") ?: JSONArray()
            (0 until a.length()).mapNotNull { a.optJSONObject(it) }.flatMap { o -> val y = (o.optString("release_date") + o.optString("first_air_date")).take(4).toIntOrNull() ?: 0; listOf(o.optString("title"), o.optString("name"), o.optString("original_title"), o.optString("original_name")).filter { it.isNotEmpty() }.distinct().map { Pair(it, y) } }
        }
    } catch (e: Exception) { emptyList() }

    /** The genres alone, with one or two questions. Zero when TMDB does not know the title. */
    fun genres(t: Title): Int {
        if (key().isBlank()) throw IOException("no key")
        val hit = search(t, if (t.show) "tv" else "movie") ?: search(t, if (t.show) "movie" else "tv") ?: return 0
        val a = hit.optJSONArray("genre_ids") ?: return 0; return Genres.mask(List(a.length()) { a.optInt(it) })
    }

    private fun search(t: Title, kind: String): JSONObject? {
        val name = t.title.replace(Regex("(?<=\\w)-(?=\\w)"), " ")
        fun look(year: Boolean): JSONObject? {
            val l = ask("/search/$kind?include_adult=false&query=" + URLEncoder.encode(name, "UTF-8") + if (year && t.year > 0) (if (kind == "tv") "&first_air_date_year=" else "&year=") + t.year else "").optJSONArray("results") ?: return null
            return (0 until minOf(l.length(), 10)).mapNotNull { l.optJSONObject(it) }.maxByOrNull { score(t, it) }?.takeIf { score(t, it) >= 2 }
        }
        return look(true) ?: look(false)
    }

    private fun find(t: Title): String {
        val kind = if (t.show) "tv" else "movie"
        val hit = search(t, kind) ?: return "{}"
        val d = ask("/$kind/${hit.getInt("id")}?append_to_response=credits"); val cast = JSONArray(); val genres = JSONArray()
        d.optJSONObject("credits")?.optJSONArray("cast")?.let { a -> for (i in 0 until minOf(a.length(), 8)) a.optJSONObject(i)?.let { cast.put(JSONObject().put("name", it.optString("name")).put("as", it.optString("character"))) } }
        d.optJSONArray("genres")?.let { a -> for (i in 0 until minOf(a.length(), 4)) a.optJSONObject(i)?.let { genres.put(it.optString("name")) } }
        val crew = d.optJSONObject("credits")?.optJSONArray("crew"); var by = ""; if (crew != null) for (i in 0 until crew.length()) crew.optJSONObject(i)?.let { if (by.isEmpty() && it.optString("job") == "Director") by = it.optString("name") }
        return JSONObject().put("id", hit.getInt("id")).put("rating", Math.round(d.optDouble("vote_average", 0.0).let { if (it.isNaN()) 0.0 else it } * 10) / 10.0).put("votes", d.optInt("vote_count")).put("story", d.optString("overview")).put("minutes", d.optInt("runtime")).put("by", by).put("genres", genres).put("cast", cast).toString()
    }
    /** Only a film with the same name counts; the year decides between namesakes. */
    private fun score(t: Title, o: JSONObject): Int {
        val want = norm(t.title).replace(" ", ""); val names = listOf("title", "name", "original_title", "original_name").map { norm(o.optString(it)).replace(" ", "") }.filter { it.isNotEmpty() }
        val y = (o.optString("release_date") + o.optString("first_air_date")).take(4).toIntOrNull() ?: 0; val near = t.year > 0 && y > 0 && Math.abs(t.year - y) <= 1
        return (if (want in names) 3 else if (want.length > 5 && names.any { it.startsWith(want) || (it.length > 5 && want.startsWith(it)) }) 1 else -5) + if (near) 2 else if (t.year > 0 && y > 0) -2 else 0
    }
}
