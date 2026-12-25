package app.porda

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** One place films come from. The password is never kept, only the pass the server gave for it. */
class Source(val id: String, val name: String, val kind: String, val url: String = "", val user: String = "", val uid: String = "", val token: String = "", val save: Boolean = true, val open: Boolean = false)

/** The servers this phone knows, and the one in use. */
class Servers(private val file: File) {
    companion object {
        const val HOME = "main"
        val DHAKA = Source(HOME, "DhakaFlix", "h5ai")
        @Volatile private var known: List<Source> = listOf(DHAKA)
        fun find(id: String): Source? = known.firstOrNull { it.id == id }
        /** The full address of a file. The host "@id" is a server of the list above: its address and pass are filled in here and nowhere else. */
        fun url(host: String, href: String): String {
            if (!host.startsWith("@")) return "http://$host$href"
            val s = find(host.substring(1)) ?: return "http://server.removed.invalid/"
            return s.url + href + (if (href.contains('?')) "&" else "?") + "api_key=" + s.token
        }
        /** What a download remembers, so that it still works after signing in again. */
        fun keep(host: String, href: String) = if (host.startsWith("@")) "$host|$href" else url(host, href)
        fun resolve(kept: String): String { val i = kept.indexOf('|'); return if (kept.startsWith("@") && i > 0) url(kept.substring(0, i), kept.substring(i + 1)) else kept }
    }
    private var using = HOME
    /** Tells the server which installation this is; made once. */
    var device = ""; private set

    init {
        try { val o = JSONObject(file.readText()); device = o.optString("device"); using = o.optString("using", HOME); val a = o.optJSONArray("list") ?: JSONArray()
            known = listOf(DHAKA) + (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map { Source(it.getString("id"), it.getString("name"), it.getString("kind"), it.getString("url"), it.optString("user"), it.optString("uid"), it.optString("token"), it.optBoolean("save", true), it.optBoolean("open")) }
        } catch (e: Exception) { known = listOf(DHAKA) }
        if (device.isEmpty()) { device = java.util.UUID.randomUUID().toString().replace("-", "").take(16); write() }
    }
    private fun write() {
        val a = JSONArray(); for (s in known) if (s.id != HOME) a.put(JSONObject().put("id", s.id).put("name", s.name).put("kind", s.kind).put("url", s.url).put("user", s.user).put("uid", s.uid).put("token", s.token).put("save", s.save).put("open", s.open))
        try { val t = File(file.path + ".tmp"); t.writeText(JSONObject().put("device", device).put("using", using).put("list", a).toString()); if (!t.renameTo(file)) { file.delete(); t.renameTo(file) } } catch (e: IOException) { }
    }
    val all: List<Source> get() = known
    val current: Source get() = find(using) ?: DHAKA
    @Synchronized fun use(id: String): Boolean { if (find(id) == null || id == using) return false; using = id; write(); return true }
    /** Adds a server, or puts a new sign-in in the place of the old one. */
    @Synchronized fun put(s: Source) { known = if (find(s.id) != null) known.map { if (it.id == s.id) s else it } else known + s; write() }
    @Synchronized fun remove(id: String): Boolean { if (id == HOME || find(id) == null) return false; if (using == id) using = HOME; known = known.filter { it.id != id }; write(); return true }

    /** Does it answer on the network this phone is in now? */
    fun answers(s: Source): Boolean = if (s.kind == "h5ai") Library.SERVERS.any { knock(it.host) } else try { Emby.public(s.url, 3000); true } catch (e: Exception) { false }
    private fun knock(host: String) = try { Socket().use { it.connect(InetSocketAddress(host.substringBefore(':'), host.substringAfter(':', "80").toInt()), 1500) }; true } catch (e: Exception) { false }

    /** For the pages: without passes. Asks all servers at once. */
    fun json(): String {
        val l = known; val pool = Executors.newFixedThreadPool(minOf(8, l.size)); val on = l.map { pool.submit(Callable { answers(it) }) }; pool.shutdown()
        val a = JSONArray(); l.forEachIndexed { i, s -> a.put(JSONObject().put("id", s.id).put("name", s.name).put("url", s.url).put("user", s.user).put("fixed", s.id == HOME).put("now", s.id == current.id).put("on", try { on[i].get(6, TimeUnit.SECONDS) } catch (e: Exception) { false })) }
        return JSONObject().put("servers", a).toString()
    }
}
