package app.porda

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/** Reads an Emby server: its sections, films, series and episodes. Jellyfin has the same ancestors and answers the same questions. */
class Emby(private val s: Source) {
    /** Something the person can do something about; the text is shown as it is. */
    class Problem(m: String) : IOException(m)
    class Found(val base: String, val name: String, val product: String)

    companion object {
        private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
        private fun who(device: String) = "MediaBrowser Client=\"Zinema\", Device=\"Zinema\", DeviceId=\"$device\", Version=\"1\""
        private fun read(c: HttpURLConnection, most: Int = 60_000_000): String = c.inputStream.bufferedReader(Charsets.UTF_8).use { r -> val b = StringBuilder(); val x = CharArray(16384); while (true) { val n = r.read(x); if (n < 0) break; b.append(x, 0, n); if (b.length > most) throw IOException("answer too long") }; b.toString() }

        /** What the person typed, as addresses to try: with and without "/emby", http before https when nothing was said. */
        fun addresses(typed: String): List<String> {
            var t = typed.trim().trimEnd('/').substringBefore('#').substringBefore('?').trimEnd('/')
            t = t.removeSuffix("/web/index.html").removeSuffix("/web").removeSuffix("/emby").trimEnd('/')
            if (t.isEmpty() || t.any { it.isWhitespace() }) return emptyList()
            val full = if (Regex("^https?://", RegexOption.IGNORE_CASE).containsMatchIn(t)) listOf(t) else if (t.contains("://")) return emptyList() else listOf("http://$t", "https://$t")
            val port = full.filter { it.startsWith("http://", true) && !Regex("//[^/]*:\\d+").containsMatchIn(it) }.map { Regex("^(http://[^/]+)", RegexOption.IGNORE_CASE).replace(it, "$1:8096") }
            return (full + port).flatMap { listOf("$it/emby", it) }
        }
        fun public(base: String, timeout: Int): Found {
            val c = Net.open("$base/System/Info/Public", timeout)
            try {
                if (c.responseCode != 200) throw IOException("answer ${c.responseCode}")
                val o = try { JSONObject(read(c, 200_000)) } catch (e: org.json.JSONException) { throw IOException("not Emby") }
                if (o.optString("Id").isEmpty() || !o.has("Version")) throw IOException("not Emby")
                return Found(base, o.optString("ServerName").ifEmpty { "Emby" }, o.optString("ProductName"))
            } finally { c.disconnect() }
        }
        /** Finds the server behind what was typed. */
        fun look(typed: String): Found {
            val l = addresses(typed); if (l.isEmpty()) throw Problem("This is not an address. Type it like 192.168.1.5:8096")
            val pool = java.util.concurrent.Executors.newFixedThreadPool(l.size); var heard = false
            try {
                val f = l.map { a -> pool.submit(java.util.concurrent.Callable { try { public(a, 6000) } catch (e: IOException) { if (e.message == "not Emby" || e.message?.startsWith("answer") == true) heard = true; null } }) }
                for (x in f) x.get()?.let { return it }
            } finally { pool.shutdownNow() }
            throw Problem(if (heard) "This kind of server is not supported yet. Emby and Jellyfin work." else "This server does not answer on this Wi-Fi.")
        }
        /** Without a name the server's only open guest is taken. */
        fun signIn(f: Found, user: String, pass: String, device: String, id: String = ""): Source {
            var name = user.trim()
            if (name.isEmpty()) {
                val a = try { val c = Net.open("${f.base}/Users/Public", 8000); try { if (c.responseCode == 200) JSONArray(read(c, 2_000_000)) else JSONArray() } finally { c.disconnect() } } catch (e: Exception) { JSONArray() }
                val open = (0 until a.length()).mapNotNull { a.optJSONObject(it) }.filter { !it.optBoolean("HasPassword", true) }.map { it.optString("Name") }
                name = open.singleOrNull() ?: open.firstOrNull { it.contains("guest", true) } ?: throw Problem(if (open.isEmpty()) "This server asks who you are. Type a user name." else "Type a user name: ${open.take(6).joinToString(", ")}")
            }
            val c = Net.open("${f.base}/Users/AuthenticateByName", 12000)
            try {
                val b = JSONObject().put("Username", name).put("Pw", pass).toString().toByteArray()
                c.requestMethod = "POST"; c.doOutput = true; c.setRequestProperty("Content-Type", "application/json"); c.setRequestProperty("X-Emby-Authorization", who(device)); c.setRequestProperty("Authorization", who(device)); c.setFixedLengthStreamingMode(b.size); c.outputStream.use { it.write(b) }
                when (val n = c.responseCode) { 200 -> {}; 400, 401, 403 -> throw Problem(if (pass.isEmpty()) "This user needs a password, or the name is wrong." else "The user name or the password is wrong."); else -> throw IOException("answer $n") }
                val o = JSONObject(read(c, 2_000_000)); val u = o.getJSONObject("User"); val may = u.optJSONObject("Policy") ?: JSONObject()
                if (!may.optBoolean("EnableMediaPlayback", true)) throw Problem("This user may not play anything on this server.")
                return Source(id.ifEmpty { hash("emby" + f.base + u.getString("Id")).replace('-', 'x').replace('_', 'x') }, f.name, "emby", f.base, name, u.getString("Id"), o.getString("AccessToken"), may.optBoolean("EnableContentDownloading", true), pass.isEmpty())
            } finally { c.disconnect() }
        }

        private val SKIP = setOf("music", "books", "livetv", "playlists", "boxsets", "photos", "games", "musicvideos", "audiobooks", "homevideos", "folders", "channels")
        private val GENRES = mapOf("sci-fi" to 878, "science fiction" to 878, "sci-fi & fantasy" to 10765, "action & adventure" to 10759, "kids" to 10762, "children" to 10751, "war & politics" to 10768, "soap" to 10766, "news" to 10763, "talk" to 10767, "talk show" to 10767, "musical" to 10402, "biography" to 36, "anime" to 16, "reality-tv" to 10764, "suspense" to 53)
        fun genre(names: List<String>): Int = Genres.mask(names.mapNotNull { n -> val k = n.trim().lowercase(); GENRES[k] ?: Genres.ALL.firstOrNull { it.name.lowercase() == k }?.id })
        /** How sharp a picture is by its size; wide films are lower than their class. */
        fun res(w: Int, h: Int): Int { val x = maxOf(h, w * 9 / 16); return if (x <= 0) 0 else listOf(2160, 1080, 720, 576, 480).firstOrNull { x >= it * 0.93 } ?: 0 }
        fun time(s: String): Long = try { SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.parse(s.take(19))?.time ?: 0 } catch (e: Exception) { 0 }
    }

    private var now = s
    private fun ask(path: String, again: Boolean = true): String {
        val c = Net.open(now.url + path, 30000)
        try {
            c.setRequestProperty("X-Emby-Token", now.token); c.setRequestProperty("Accept", "application/json")
            val n = c.responseCode
            if (n == 401 && again) {   // the pass ran out: guests come in again by themselves
                if (!now.open) throw Problem("${now.name} asks you to sign in again. Remove it and add it once more.")
                now = signIn(Found(now.url, now.name, ""), now.user, "", device, now.id); renewed(now); return ask(path, false)
            }
            if (n != 200) throw IOException("${now.name} answered $n"); return read(c)
        } finally { c.disconnect() }
    }
    /** Set by the app: keeps a new pass. */
    var renewed: (Source) -> Unit = { }
    var device = "zinema"
    private fun list(o: JSONObject): List<JSONObject> { val a = o.optJSONArray("Items") ?: return emptyList(); return (0 until a.length()).mapNotNull { a.optJSONObject(it) } }
    private val me get() = "/Users/${now.uid}"

    fun count(): Int = JSONObject(ask("$me/Items?Recursive=true&IncludeItemTypes=Movie,Series&Limit=1&EnableImages=false")).optInt("TotalRecordCount")

    /** The sections, each with the id the server knows it by. */
    fun sections(): List<Pair<String, Category>> = list(JSONObject(ask("$me/Views"))).filter { it.optString("CollectionType").lowercase() !in SKIP && it.optString("Type") != "Channel" }.map { v ->
        val name = v.optString("Name"); val kind = v.optString("CollectionType").lowercase()
        Pair(v.getString("Id"), Category("e" + hash(now.id + v.getString("Id")).filter { it.isLetterOrDigit() }.take(9), name, if (Regex("anim|cartoon", RegexOption.IGNORE_CASE).containsMatchIn(name)) "Animation" else if (kind == "tvshows") "Series" else "Movies", if (kind == "tvshows") 1 else 0))
    }
    /** Changes when a film or an episode was added or removed. */
    fun print(section: String): String { val o = JSONObject(ask("$me/Items?ParentId=${enc(section)}&Recursive=true&IncludeItemTypes=Movie,Episode,Video&SortBy=DateCreated&SortOrder=Descending&Limit=1&Fields=DateCreated&EnableImages=false&EnableUserData=false")); val x = list(o).firstOrNull(); return hash("${o.optInt("TotalRecordCount")} ${x?.optString("Id")} ${x?.optString("DateCreated")}") }

    fun titles(section: String, cat: Category): List<Pair<Title, Int>> {
        // The number of episodes only comes along when the user data is asked for too.
        val out = ArrayList<Pair<Title, Int>>(); var at = 0
        while (true) {
            val o = JSONObject(ask("$me/Items?ParentId=${enc(section)}&Recursive=true&IncludeItemTypes=Movie,Series,Video&Fields=DateCreated,ProductionYear,EndDate,RecursiveItemCount,ChildCount,Genres,Path,Width,Height&EnableImageTypes=Primary&ImageTypeLimit=1&SortBy=SortName&SortOrder=Ascending&StartIndex=$at&Limit=400"))
            val l = list(o); for (x in l) title(x, cat)?.let { out.add(it) }
            at += l.size; if (l.isEmpty() || at >= o.optInt("TotalRecordCount") || at > 200_000) break
        }
        return out
    }
    private fun title(x: JSONObject, cat: Category): Pair<Title, Int>? {
        val id = x.optString("Id"); val name = x.optString("Name").trim(); if (id.isEmpty() || name.isEmpty()) return null
        val show = x.optString("Type") == "Series"; val pic = x.optJSONObject("ImageTags")?.optString("Primary") ?: ""; val file = x.optString("Path").substringAfterLast('/').substringAfterLast('\\')
        val g = x.optJSONArray("Genres"); val (cam, audio) = Parse.traits(file)
        return Pair(Title(hash(now.id + "/" + id), cat.key, "@" + now.id, name, x.optInt("ProductionYear"), if (show) x.optString("EndDate").take(4).toIntOrNull() ?: 0 else 0, 0, show, "", res(x.optInt("Width"), x.optInt("Height")), cam, audio, time(x.optString("DateCreated")),
            if (pic.isEmpty()) "" else "/Items/$id/Images/Primary?tag=${enc(pic)}&maxWidth=1080&quality=90", if (show) maxOf(1, x.optInt("RecursiveItemCount")) else 1, if (show) maxOf(1, x.optInt("ChildCount")) else 1, id), genre(List(g?.length() ?: 0) { g!!.optString(it) }))
    }

    /** The files of a title: the versions of a film, or every episode. */
    fun files(t: Title): List<Video> {
        if (!t.show) return videos(JSONObject(ask("$me/Items/${enc(t.dir)}?Fields=MediaSources")), t.title, "", "", null)
        val l = list(JSONObject(ask("/Shows/${enc(t.dir)}/Episodes?UserId=${now.uid}&Fields=MediaSources,Path&EnableUserData=false&EnableImages=false")))
        return l.filter { it.optString("LocationType") != "Virtual" && it.optJSONArray("MediaSources")?.length() ?: 0 > 0 }.flatMap { e ->
            val s = e.optInt("ParentIndexNumber", -1); val n = e.optInt("IndexNumber", -1)
            videos(e, t.title + if (s >= 0 && n >= 0) " S%02dE%02d".format(Locale.US, s, n) else " " + e.optString("Name"), if (s > 0) "Season %02d".format(Locale.US, s) else if (s == 0) "Specials" else e.optString("SeasonName"), if (s > 0 && n >= 0) "Season $s Episode $n" else e.optString("Name"), n.takeIf { it >= 0 })
        }
    }
    private fun videos(o: JSONObject, name: String, group: String, label: String, ep: Int?): List<Video> {
        val a = o.optJSONArray("MediaSources") ?: return emptyList()
        return (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map { m ->
            val item = m.optString("ItemId").ifEmpty { o.getString("Id") }; val id = m.optString("Id"); val ext = (m.optString("Container").ifEmpty { "mkv" }).substringBefore(',').filter { it.isLetterOrDigit() }.take(5); val st = m.optJSONArray("MediaStreams") ?: JSONArray(); val streams = (0 until st.length()).mapNotNull { st.optJSONObject(it) }
            val v = streams.firstOrNull { it.optString("Type") == "Video" }; val r = if (v == null) res(o.optInt("Width"), o.optInt("Height")) else res(v.optInt("Width"), v.optInt("Height"))
            val file = m.optString("Path").substringAfterLast('/').substringAfterLast('\\').ifEmpty { "$name.$ext" }.let { if (it.contains('.')) it else "$it.$ext" }
            val subs = streams.filter { it.optString("Type") == "Subtitle" && it.optBoolean("IsExternal") && it.optBoolean("IsTextSubtitleStream") }.map { x -> val k = if (x.optString("Codec").lowercase() in setOf("ass", "ssa")) "ass" else "srt"; Sub((x.optString("DisplayTitle").ifEmpty { x.optString("Language").ifEmpty { "Subtitle" } }) + "." + k, "/Videos/$item/${enc(id)}/Subtitles/${x.optInt("Index")}/Stream.$k") }
            Video(hash(now.id + "/" + item + "/" + id), "/Videos/$item/stream.$ext?Static=true&MediaSourceId=${enc(id)}", file, label.ifEmpty { m.optString("Name").ifEmpty { name } }, ep, group, r, m.optLong("Size"), subs)
        }
    }

    /** Rating, story and cast as the server tells them, in the shape of [About]. Empty when it knows no story. */
    fun about(t: Title): String {
        val o = JSONObject(ask("$me/Items/${enc(t.dir)}?Fields=People,Overview,Genres,CommunityRating")); if (o.optString("Overview").isEmpty()) return "{}"
        val p = o.optJSONArray("People") ?: JSONArray(); val people = (0 until p.length()).mapNotNull { p.optJSONObject(it) }; val cast = JSONArray(); people.filter { it.optString("Type") == "Actor" }.take(8).forEach { cast.put(JSONObject().put("name", it.optString("Name")).put("as", it.optString("Role"))) }
        val g = o.optJSONArray("Genres") ?: JSONArray(); val genres = JSONArray(); for (i in 0 until minOf(4, g.length())) genres.put(g.optString(i))
        val r = o.optDouble("CommunityRating", 0.0).let { if (it.isNaN()) 0.0 else it }
        return JSONObject().put("rating", Math.round(r * 10) / 10.0).put("votes", if (r > 0) 100 else 0).put("story", o.optString("Overview").replace(Regex("<[^>]+>"), " ").trim()).put("minutes", if (t.show) 0 else (o.optLong("RunTimeTicks") / 600_000_000).toInt()).put("by", people.firstOrNull { it.optString("Type") == "Director" }?.optString("Name") ?: "").put("genres", genres).put("cast", cast).put("from", now.name).toString()
    }
}
