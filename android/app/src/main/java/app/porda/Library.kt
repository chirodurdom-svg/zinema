package app.porda

import java.io.File
import java.io.InputStream
import java.io.Reader
import java.net.HttpURLConnection
import java.net.URL
import java.util.Calendar
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min

class Server(val host: String, val root: String)

/** One separately synced part of the library: a movie section, or one letter folder of a series section. */
class Shelf(val id: String, val cat: Category, val host: String, val root: String, val scan: String, val print: String, val full: Long, val titles: List<Title>)

/** Talks to the media servers. */
object Net {
    fun open(url: String, timeout: Int): HttpURLConnection = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = min(timeout, 8000); readTimeout = timeout
        setRequestProperty("User-Agent", "FilmApp")   // without one the servers answer with an empty page
    }

    private fun quote(s: String): String { val b = StringBuilder(); Json.str(b, s); return b.toString() }

    private fun ask(host: String, href: String, body: String, timeout: Int): List<Remote> {
        val c = open("http://$host$href?", timeout)
        try {
            c.requestMethod = "POST"; c.doOutput = true; c.setRequestProperty("Content-Type", "application/json")
            val b = body.toByteArray(); c.setFixedLengthStreamingMode(b.size); c.outputStream.use { it.write(b) }
            if (c.responseCode != 200) throw java.io.IOException("$host answered ${c.responseCode}")
            return c.inputStream.bufferedReader(Charsets.UTF_8).use { Json.remotes(it) }
        } finally { c.disconnect() }
    }

    /** What lies directly in a folder. */
    fun folder(host: String, href: String): List<Remote> = ask(host, href, "{\"action\":\"get\",\"items\":{\"href\":${quote(href)},\"what\":1}}", 20000)
        .filter { it.href != href && it.href.startsWith(href) && it.href.indexOf('/', href.length).let { i -> i < 0 || i == it.href.length - 1 } }

    /** Every file below a folder, in one request; folder by folder when that is too much for the server. */
    fun tree(host: String, href: String, level: Int = 0): List<Remote> = try {
        ask(host, href, "{\"action\":\"get\",\"search\":{\"href\":${quote(href)},\"pattern\":\"\\\\.[a-z0-9]{2,5}$\",\"ignorecase\":true}}", 60000)
    } catch (e: java.io.IOException) {
        if (level > 1) throw e
        val out = ArrayList<Remote>()
        for (k in folder(host, href)) if (k.href.endsWith("/")) out.addAll(tree(host, k.href, level + 1)) else out.add(k)
        out
    }
}

object Json {
    /** Reads the flat objects of the first array in the answer, without holding the whole text. */
    fun remotes(r: Reader): List<Remote> {
        val out = ArrayList<Remote>(256); var c = r.read()
        while (c != -1 && c != '['.code) { if (c == '<'.code) throw java.io.IOException("not a list"); c = r.read() }
        if (c == -1) throw java.io.IOException("empty answer")
        val sb = StringBuilder(300)
        fun string(): String {
            sb.setLength(0)
            while (true) {
                var x = r.read(); if (x == -1) throw java.io.IOException("answer broke off")
                if (x == '"'.code) return sb.toString()
                if (x == '\\'.code) {
                    x = r.read()
                    when (x.toChar()) { 'n' -> sb.append('\n'); 't' -> sb.append('\t'); 'r' -> sb.append('\r'); 'b' -> sb.append('\b'); 'f' -> sb.append('\u000c')
                        'u' -> { var v = 0; repeat(4) { v = v * 16 + Character.digit(r.read(), 16) }; sb.append(v.toChar()) }
                        else -> sb.append(x.toChar()) }
                } else sb.append(x.toChar())
            }
        }
        var href = ""; var time = 0L; var size = 0L; var key = ""; var wantValue = false; val num = StringBuilder()
        fun flush() { if (num.isNotEmpty()) { val v = num.toString().toDoubleOrNull()?.toLong() ?: 0L; if (key == "time") time = v else if (key == "size") size = v; num.setLength(0) } }
        while (true) {
            c = r.read()
            when (if (c == -1) throw java.io.IOException("answer broke off") else c.toChar()) {
                '{' -> { href = ""; time = 0; size = 0; wantValue = false }
                '"' -> { val s = string(); if (!wantValue) key = s else if (key == "href") href = s }
                ':' -> wantValue = true
                ',' -> { flush(); wantValue = false }
                '}' -> { flush(); if (href.isNotEmpty()) out.add(Remote(href, time, size)); wantValue = false }
                ']' -> return out
                ' ', '\n', '\r', '\t' -> {}
                else -> if (wantValue) num.append(c.toChar())
            }
        }
    }

    fun str(b: StringBuilder, s: String) {
        b.append('"')
        for (c in s) when {
            c == '"' -> b.append("\\\""); c == '\\' -> b.append("\\\\")
            c < ' ' || c == '\u2028' || c == '\u2029' -> b.append("\\u").append(String.format("%04x", c.code))
            else -> b.append(c)
        }
        b.append('"')
    }
    fun obj(b: StringBuilder, vararg kv: Any?) {
        b.append('{'); var first = true; var i = 0
        while (i < kv.size) {
            val v = kv[i + 1]
            if (v != null) { if (!first) b.append(','); first = false; str(b, kv[i] as String); b.append(':'); when (v) { is String -> str(b, v); is Raw -> b.append(v.s); else -> b.append(v.toString()) } }
            i += 2
        }
        b.append('}')
    }
    class Raw(val s: CharSequence)
    fun <T> arr(l: Iterable<T>, f: (StringBuilder, T) -> Unit): Raw { val b = StringBuilder("["); var first = true; for (x in l) { if (!first) b.append(','); first = false; f(b, x) }; return Raw(b.append(']')) }
}

class Library(private val dir: File, private val servers: List<Server> = SERVERS, private val name: String = "", private val snapshot: () -> List<Pair<String, () -> InputStream>> = { emptyList() }, private val emby: Emby? = null) {
    companion object {
        val SERVERS = listOf(Server("172.16.50.7", "/DHAKA-FLIX-7/"), Server("172.16.50.10", "/DHAKA-FLIX-10/"), Server("172.16.50.12", "/DHAKA-FLIX-12/"), Server("172.16.50.14", "/DHAKA-FLIX-14/"))
        private const val DAY = 86_400_000L
    }

    /** Never changed once made; a sync puts a new one in its place. */
    class State(val shelves: Map<String, Shelf>) {
        val titles: List<Title> = shelves.values.flatMap { it.titles }
        val byId = HashMap<String, Title>(titles.size * 2).also { m -> titles.forEach { t -> m[t.id] = t } }
        val byCat: Map<String, List<Title>> = titles.groupBy { it.cat }
        val twins: Map<String, Int> = HashMap<String, Int>(titles.size * 2).also { m -> titles.forEach { t -> m[t.twin] = (m[t.twin] ?: 0) + 1 } }
        val cats: List<Category> = shelves.values.map { it.cat }.distinctBy { it.key }.filter { byCat[it.key] != null }.sortedBy { Parse.order(it.key) }
        val words: Set<String> by lazy { HashSet<String>().also { s -> titles.forEach { t -> t.words.forEach { w -> if (w.length > 3) s.add(w) } } } }
        fun label(k: String) = cats.firstOrNull { it.key == k }?.label ?: k
    }

    @Volatile var state = State(emptyMap()); private set
    @Volatile var version = 0; private set
    @Volatile var syncing = false; private set
    @Volatile var fresh = 0; private set
    @Volatile var lastSync = 0L; private set
    @Volatile var error = ""; private set
    /** When each title was played, for "Trending now". */
    var plays: (String) -> List<Long> = { emptyList() }
    /** Films this person has seen, and whether to leave them out of the rows and lists. */
    var watched: () -> Set<String> = { emptySet() }
    var hideWatched: () -> Boolean = { false }
    /** The only sections a kids profile may see; null shows everything. */
    @Volatile var only: Set<String>? = null
        set(v) { field = v; view = null; homeCache = null }
    @Volatile private var view: Triple<State, Set<String>, State>? = null
    /** What the pages may show. The sync always works with the whole [state]. */
    val shown: State get() {
        val s = state; val o = only ?: return s
        view?.let { if (it.first === s && it.second == o) return it.third }
        // Other servers have sections of their own: there a child sees the animation in all of them.
        if (emby != null) { known(s); val b = Genres.bit(16); return State(s.shelves.mapValues { (_, x) -> Shelf(x.id, x.cat, x.host, x.root, x.scan, x.print, x.full, if (x.cat.group == "Animation") x.titles else x.titles.filter { it.genre > 0 && it.genre and b != 0 }) }).also { view = Triple(s, o, it) } }
        return State(s.shelves.filterValues { it.cat.key in o }).also { view = Triple(s, o, it) }
    }

    /** Choices of the filter. [year] is one year ("2024") or ten of them ("1990s"). */
    class Filter(private val year: String = "", private val res: Int = 0, private val dual: Boolean = false, private val clean: Boolean = false, val hide: Boolean = false, genre: Int = 0, private val kind: String = "") {
        val bit = Genres.bit(genre)
        private val decade = year.endsWith("s"); private val from = year.removeSuffix("s").toIntOrNull() ?: 0
        val any: Boolean get() = from > 0 || res > 0 || dual || clean || hide || bit != 0 || kind.isNotEmpty()
        fun ok(t: Title, seen: Set<String>): Boolean {
            if (from > 0) { val e = maxOf(t.year, t.end); if (if (decade) e < from || t.year > from + 9 || t.year == 0 else from < t.year || from > e) return false }
            if (bit != 0 && t.genre and bit == 0 || kind.isNotEmpty() && t.show != (kind == "show")) return false
            return !(res > 0 && t.res < res) && !(dual && !t.audio.contains("Audio")) && !(clean && t.cam) && !(hide && t.id in seen)
        }
    }
    /** Set by the app; without it there are no genres. */
    var genres: Genres? = null
    private fun known(s: State): State { val g = genres; if (g != null) for (t in s.titles) if (t.genre < 0) t.genre = g.full(t); return s }
    /** New genres were learned. */
    fun learned() { for (t in state.titles) t.genre = -1; shelves = null }
    @Volatile private var shelves: Triple<State, Set<String>?, String>? = null
    /** Every genre with how much there is of it and a picture, and the sections that are no genre. */
    fun genres(): String {
        val o = only; val s = known(shown); shelves?.let { if (it.first === s && it.second == o) return it.third }
        val best = trending(s).filter { !it.cam }; val used = HashSet<String>(); val b = StringBuilder()
        fun art(l: List<Title>): String? { val t = l.firstOrNull { it.poster.isNotEmpty() && it.twin !in used } ?: l.firstOrNull { it.poster.isNotEmpty() }; if (t != null) used.add(t.twin); return t?.id }
        val kinds = listOf(28, 35, 18, 10749, 53, 27, 878, 14, 12, 80, 9648, 16, 10751, 99, 36, 10752, 10402, 37, 10764, 10767).mapNotNull { id ->
            val bit = Genres.bit(id); val l = s.titles.filter { it.genre and bit != 0 && it.cat != "tutorial" }; val n = l.mapTo(HashSet()) { it.twin }.size
            if (n < 3) null else listOf(id, Genres.ALL.first { it.id == id }.name, n, art(best.filter { it.genre and bit != 0 } + l.sortedByDescending { it.added })) }
        val rest = listOf("shows", "tutorial", "wrestling").mapNotNull { k -> s.byCat[k]?.takeIf { it.isNotEmpty() }?.let { l -> listOf(k, s.label(k), l.size, art(l.sortedByDescending { it.added })) } }
        Json.obj(b, "genres", Json.arr(kinds) { x, k -> Json.obj(x, "id", k[0], "name", k[1], "count", k[2], "art", k[3]) }, "more", Json.arr(rest) { x, k -> Json.obj(x, "cat", k[0], "name", k[1], "count", k[2], "art", k[3]) })
        return b.toString().also { shelves = Triple(s, o, it) }
    }
    private val details = ConcurrentHashMap<String, Pair<Long, Title>>()
    @Volatile private var homeCache: Pair<Long, String>? = null

    fun load() {
        val m = LinkedHashMap<String, Shelf>()
        for ((name, open) in snapshot()) try { read(open())?.let { m[it.id] = it } } catch (e: Exception) { }
        dir.listFiles()?.sortedBy { it.name }?.forEach { f ->
            if (f.name.endsWith(".tsv")) try { read(f.inputStream())?.let { s -> val o = m[s.id]; if (o == null || s.full >= o.full) m[s.id] = s } } catch (e: Exception) { f.delete() }
        }
        put(m)
    }

    private fun put(m: Map<String, Shelf>) { state = State(m); version++; homeCache = null }

    // ---- files on the phone: one line for the shelf, then one per title
    private fun clean(s: String) = if (s.indexOf('\t') < 0 && s.indexOf('\n') < 0) s else s.replace('\t', ' ').replace('\n', ' ')
    fun write(s: Shelf, to: File) {
        val tmp = File(to.path + ".tmp")
        tmp.bufferedWriter().use { w ->
            w.write(listOf("porda1", s.id, s.cat.key, s.cat.label, s.cat.group, s.cat.depth, s.host, s.root, s.scan, s.print, s.full, s.titles.size).joinToString("\t")); w.write("\n")
            for (t in s.titles) {
                val poster = if (t.poster.startsWith(t.dir)) "~" + t.poster.substring(t.dir.length) else t.poster
                w.write(listOf(t.id, clean(t.title), t.year, t.end, t.rank, if (t.show) 1 else 0, clean(t.sub), t.res, if (t.cam) 1 else 0, t.audio, t.added, poster, t.n, t.seasons, t.dir.removePrefix(s.root)).joinToString("\t")); w.write("\n")
            }
        }
        if (!tmp.renameTo(to)) { to.delete(); tmp.renameTo(to) }
    }
    fun read(input: InputStream): Shelf? = input.bufferedReader().use { r ->
        val h = r.readLine()?.split('\t') ?: return null
        if (h.size < 12 || h[0] != "porda1") return null
        val cat = Category(h[2], h[3], h[4], h[5].toInt()); val host = h[6]; val root = h[7]
        val l = ArrayList<Title>(h[11].toInt())
        while (true) {
            val f = (r.readLine() ?: break).split('\t'); if (f.size < 15) continue
            val d = root + f[14]
            l.add(Title(f[0], cat.key, host, f[1], f[2].toInt(), f[3].toInt(), f[4].toInt(), f[5] == "1", f[6], f[7].toInt(), f[8] == "1", f[9], f[10].toLong(), if (f[11].startsWith("~")) d + f[11].substring(1) else f[11], f[12].toInt(), f[13].toInt(), d))
        }
        if (l.size != h[11].toInt()) throw java.io.IOException("damaged list")
        Shelf(h[1], cat, host, root, h[8], h[9], h[10].toLong(), l)
    }

    // ---- sync
    private fun print(l: List<Remote>): String { val b = StringBuilder(); for (x in l) b.append(x.href).append(x.time); return hash(b.toString()) }

    /** The state of a section. Folders that changed in the last two days are looked into as well: a film's folder is often made first and the video copied into it later, which the folder above does not show. */
    private fun look(host: String, l: List<Remote>): String {
        val now = System.currentTimeMillis()
        return print(l + l.filter { it.href.endsWith("/") && it.time > now - 2 * DAY }.sortedByDescending { it.time }.take(12).flatMap { Net.folder(host, it.href) })
    }

    /** Asks each folder whether something changed and reads only the changed ones; once a day, or when [all], everything. */
    fun sync(all: Boolean = false): Boolean {
        synchronized(this) { if (syncing) return false; syncing = true }
        val before = version; val problems = java.util.Collections.synchronizedList(ArrayList<String>())
        try {
            dir.mkdirs()
            if (emby != null) { try { sections(emby, all) } catch (e: Throwable) { problems.add(e.message ?: "$e") }; if (problems.isEmpty()) lastSync = System.currentTimeMillis(); return version != before }
            val pool = Executors.newFixedThreadPool(servers.size)
            for (s in servers) pool.execute {
                try {
                    for (r in Net.folder(s.host, s.root)) {
                        if (!r.href.endsWith("/")) continue
                        val name = Parse.decode(r.href.substring(s.root.length, r.href.length - 1))
                        val roots = if (Parse.isSplit(name)) Net.folder(s.host, r.href).map { it.href }.filter { it.endsWith("/") } else listOf(r.href)
                        for (root in roots) try { category(s.host, root, all) } catch (e: Throwable) { problems.add("${s.host}: ${e.message ?: e}") }
                    }
                } catch (e: Throwable) { problems.add("${s.host}: ${e.message ?: e}") }   // server down: the old list stays
            }
            pool.shutdown(); pool.awaitTermination(15, TimeUnit.MINUTES)
            if (problems.isEmpty()) lastSync = System.currentTimeMillis()
        } finally { error = problems.firstOrNull() ?: ""; syncing = false }
        return version != before
    }

    /** The same for an Emby server: it says itself what it has. */
    private fun sections(e: Emby, all: Boolean) {
        val l = e.sections(); val now = System.currentTimeMillis()
        for ((id, cat) in l) {
            val print = e.print(id); val old = state.shelves[cat.key]; if (old != null && !all && old.print == print && old.cat.label == cat.label && now - old.full < DAY) continue
            val found = e.titles(id, cat); genres?.learn(found); store(cat.key, cat, found.firstOrNull()?.first?.host ?: "@", "", id, print, found.map { it.first }, old, now)
        }
        val keys = l.map { it.second.key }.toSet(); val gone = state.shelves.values.filter { it.id !in keys }
        if (gone.isNotEmpty()) synchronized(this) { put(state.shelves.filterKeys { it in keys }); gone.forEach { File(dir, it.id + ".tsv").delete() } }
    }

    private fun category(host: String, root: String, all: Boolean) {
        val cat = Parse.category(Parse.decode(root.trimEnd('/').substringAfterLast('/')))
        val top = Net.folder(host, root)
        if (cat.depth < 2) { shelf(cat.key, cat, host, root, root, look(host, top), all); return }
        val kids = top.filter { it.href.endsWith("/") }
        for (k in kids) shelf(cat.key + "~" + hash(k.href), cat, host, root, k.href, look(host, Net.folder(host, k.href)), all)
        if (kids.isNotEmpty()) {   // letter folders that were renamed or removed
            val now = kids.map { cat.key + "~" + hash(it.href) }.toSet()
            val gone = state.shelves.values.filter { it.cat.key == cat.key && it.id !in now }
            if (gone.isNotEmpty()) synchronized(this) { put(state.shelves.filterKeys { k -> gone.none { it.id == k } }); gone.forEach { File(dir, it.id + ".tsv").delete() } }
        }
    }

    private fun shelf(id: String, cat: Category, host: String, root: String, scan: String, print: String, all: Boolean) {
        val old = state.shelves[id]; val now = System.currentTimeMillis()
        // Folder dates do not show a new episode inside an old season, so series are read again more often.
        val age = if (cat.depth > 0) DAY / 6 else DAY
        if (old != null && !all && old.print == print && now - old.full < age) return
        val files = Net.tree(host, scan)
        val titles = Parse.build(cat, host, root, files)
        if (titles.isEmpty()) { if (old == null || old.titles.isEmpty()) return; throw java.io.IOException("empty list, kept the old one") }
        store(id, cat, host, root, scan, print, titles, old, now)
    }
    private fun store(id: String, cat: Category, host: String, root: String, scan: String, print: String, titles: List<Title>, old: Shelf?, now: Long) {
        if (old != null && now - old.full < 3 * DAY) {
            // Appeared since the last look: it counts as uploaded now, whatever date the file carries.
            val was = HashMap<String, Title>(old.titles.size * 2); old.titles.forEach { was[it.id] = it }
            for (t in titles) { val o = was[t.id]; if (o == null || t.n > o.n) { t.added = now; fresh++ } else t.added = max(t.added, o.added) }
        }
        val s = Shelf(id, cat, host, root, scan, print, now, titles)
        write(s, File(dir, id + ".tsv"))
        synchronized(this) { put(LinkedHashMap(state.shelves).also { it[id] = s }) }
    }

    // ---- one title with its files, fresh from the server
    fun detail(id: String, fresh: Long = 10 * 60_000L): Title? {
        val t = state.byId[id] ?: return null
        details[id]?.let { if (System.currentTimeMillis() - it.first < fresh) return it.second }
        if (emby != null) { val l = emby.files(t); if (l.isEmpty()) throw java.io.IOException("This title is no longer on the server."); return Title(t.id, t.cat, t.host, t.title, t.year, t.end, t.rank, t.show, t.sub, t.res, t.cam, t.audio, t.added, t.poster, l.size, l.map { it.group }.distinct().size, t.dir).also { it.files = l; if (details.size > 60) details.clear(); details[id] = Pair(System.currentTimeMillis(), it) } }
        val s = state.shelves.values.first { it.cat.key == t.cat }
        val files = if (t.dir.endsWith("/")) Net.tree(t.host, t.dir, 1) else listOf(Remote(t.dir, t.added, 1_000_000_000L))
        val full = Parse.build(s.cat, t.host, s.root, files, true).firstOrNull { it.id == id } ?: throw java.io.IOException("This title is no longer on the server.")
        if (details.size > 60) details.clear()
        details[id] = Pair(System.currentTimeMillis(), full)
        return full
    }

    // ---- answers for the pages, in the same shape as the website's /api
    private fun card(b: StringBuilder, i: Title, s: State, vararg more: Any?) = Json.obj(b,
        "id", i.id, "seen", (i.id in seenNow()).takeIf { it }, "title", i.title, "year", i.year.takeIf { it > 0 }, "end", i.end.takeIf { it > 0 }, "cat", i.cat, "catLabel", s.label(i.cat), "res", i.res, "cam", i.cam,
        "audio", i.audio, "show", i.show, "n", i.n, "added", i.added, "rank", i.rank.takeIf { i.cat == "imdb" && it > 0 }, "art", hash(i.poster).substring(0, 6), "pic", i.poster.isNotEmpty(), *more)
    @Volatile private var seen: Pair<Long, Set<String>>? = null
    private fun seenNow(): Set<String> { seen?.let { if (System.currentTimeMillis() - it.first < 1500) return it.second }; return watched().also { seen = Pair(System.currentTimeMillis(), it) } }
    private fun cards(l: List<Title>, s: State) = Json.arr(l) { b, i -> card(b, i, s) }

    fun unique(l: List<Title>, limit: Int, perCat: Int = Int.MAX_VALUE): List<Title> {
        val seen = HashSet<String>(); val count = HashMap<String, Int>(); val out = ArrayList<Title>()
        for (i in l) {
            if ((count[i.cat] ?: 0) >= perCat || !seen.add(i.twin)) continue
            count[i.cat] = (count[i.cat] ?: 0) + 1; out.add(i); if (out.size >= limit) break
        }
        return out
    }

    private fun trending(s: State): List<Title> {
        val now = System.currentTimeMillis(); val year = Calendar.getInstance().get(Calendar.YEAR)
        val l = ArrayList<Pair<Double, Title>>()
        for (i in s.titles) {
            if (i.poster.isEmpty() || i.year == 0 || i.cat == "tutorial" || i.cat == "wrestling") continue
            val p = plays(i.id)
            if (i.year < year - 1 && p.isEmpty() && !(i.show && now - i.added < 20 * DAY)) continue
            val w = min(p.count { now - it < 30 * DAY }, 5)
            l.add(Pair(w * 1.5 + 4 * exp(-(now - i.added).toDouble() / (30 * DAY)) + (if (i.end > 0) i.end else i.year) - year + 1 + min(s.twins[i.twin]!! - 1, 3) * 0.6 - (if (i.cam) 0.7 else 0.0), i))
        }
        return l.sortedByDescending { it.first }.map { it.second }
    }

    /** The name of the server these films come from. */
    var serverName = ""
    var howMany: () -> Int = { 1 }
    fun status(): String { val s = shown; val b = StringBuilder()
        Json.obj(b, "name", name, "server", serverName, "servers", howMany(), "version", version, "titles", s.titles.size, "syncing", syncing, "lastSync", lastSync, "fresh", fresh, "error", error,
            "cats", Json.arr(s.cats) { x, c -> Json.obj(x, "key", c.key, "label", c.label, "group", c.group, "count", s.byCat[c.key]!!.size) }); return b.toString() }

    fun played() { homeCache = null; seen = null }
    fun home(): String {
        homeCache?.let { if (System.currentTimeMillis() - it.first < 60_000) return it.second }
        val s = shown; val v = version; val o = only; val out = if (hideWatched()) seenNow() else emptySet(); fun List<Title>.left() = if (out.isEmpty()) this else filter { it.id !in out }
        val trend = trending(s).left()
        class Row(val key: String, val title: String, val more: String?, val l: List<Title>)
        val rows = arrayListOf(Row("trending", "Trending now", null, unique(trend, 24, 5)),
            Row("recent", "Recently uploaded", "/recent", unique(s.titles.filter { it.cat != "tutorial" }.left().sortedByDescending { it.added }, 30)))
        for (c in s.cats) { val l = s.byCat[c.key]!!.left(); if (l.isEmpty()) continue; rows.add(Row(c.key, c.label, "/c/${c.key}", unique(if (c.key == "imdb") l.sortedBy { it.rank } else l.sortedByDescending { it.added }, 24))) }
        val b = StringBuilder()
        Json.obj(b, "hero", Json.arr(unique(trend.filter { !it.cam }, 11, 2).let { h -> if (h.size >= 11) h else unique(h + s.titles.filter { it.poster.isNotEmpty() && !it.cam && it.cat != "tutorial" }.left().sortedByDescending { it.added }, 11) }) { x, i -> card(x, i, s, "seasons", if (i.show) i.seasons else 0) },
            "rows", Json.arr(rows) { x, r -> Json.obj(x, "key", r.key, "title", r.title, "more", r.more, "items", cards(r.l, s)) })
        return b.toString().also { if (v == version && o == only) homeCache = Pair(System.currentTimeMillis(), it) }
    }

    fun list(cat: String, sub: String, sort: String, page: Int, f: Filter = Filter(), size: Int = 60): String {
        val s = if (f.bit != 0) known(shown) else shown; var l = if (cat.isNotEmpty()) s.byCat[cat] ?: emptyList() else s.titles.filter { it.cat != "tutorial" }
        val yr = Regex("^\\d{4}")
        val subs = if (cat.isEmpty()) emptyList() else l.map { it.sub }.filter { it.isNotEmpty() }.distinct().sortedWith { a, b -> if (yr.containsMatchIn(a) && yr.containsMatchIn(b)) b.compareTo(a) else a.compareTo(b, true) }
        if (sub.isNotEmpty()) l = l.filter { it.sub == sub }
        val years = l.map { it.year }.filter { it > 0 }.distinct().sortedDescending()
        val hide = f.hide || hideWatched(); if (f.any || hide) { val w = seenNow(); l = l.filter { f.ok(it, w) && !(hide && it.id in w) } }
        l = when (sort) {
            "title" -> l.sortedWith { a, b -> Parse.natural(a.title, b.title) }
            "year" -> l.sortedWith(compareByDescending<Title> { it.year }.thenByDescending { it.added })
            "rank" -> l.sortedBy { if (it.rank > 0) it.rank else 999 }
            else -> l.sortedByDescending { it.added }
        }
        if (cat.isEmpty()) l = unique(l, if (f.any) Int.MAX_VALUE else 600)
        val b = StringBuilder(); Json.obj(b, "total", l.size, "subs", Json.arr(subs) { x, i -> Json.str(x, i) }, "years", Json.arr(years) { x, i -> x.append(i) }, "items", cards(l.drop(page * size).take(size), s)); return b.toString()
    }

    /**
     * Something for tonight: a good copy, not seen yet. For someone who has watched a few things it follows them:
     * first what people with the same taste liked ([similar], from TMDB), then the same section, kind and years.
     */
    fun random(cat: String, f: Filter, recent: List<String> = emptyList(), similar: (Title) -> List<Pair<String, Int>> = { emptyList() }): String {
        val s = if (f.bit != 0) known(shown) else shown; val w = seenNow(); val known = recent.toSet()
        val pool = (if (cat.isEmpty()) s.titles else s.byCat[cat] ?: emptyList()).filter { it.poster.isNotEmpty() && it.id !in w && it.id !in known && f.ok(it, w) && it.cat != "tutorial" && it.cat != "wrestling" }
        val good = pool.filter { !it.cam && it.res >= 720 && it.year > 0 }
        val taste = recent.take(30).mapNotNull { s.byId[it] }.filter { cat.isEmpty() || it.cat == cat }; var t: Title? = null
        if (taste.size >= 3) {
            // What was watched lately counts more.
            fun one() = taste[(Math.random() * Math.random() * taste.size).toInt()]
            val names = HashMap<String, MutableList<Title>>(); for (x in good) names.getOrPut(x.key) { ArrayList(1) }.add(x)
            for (i in 0..1) { if (t != null) break; t = similar(one()).flatMap { (n, y) -> names[norm(n)].orEmpty().filter { y == 0 || abs(it.year - y) <= 1 } }.distinct().randomOrNull() }
            if (t == null) { val a = one(); val kind = good.filter { it.cat == a.cat && it.show == a.show }; t = kind.filter { abs(it.year - a.year) <= 6 }.ifEmpty { kind }.randomOrNull() }
        }
        t = t ?: good.filter { cat.isNotEmpty() || !it.show }.ifEmpty { pool }.randomOrNull(); val b = StringBuilder(); Json.obj(b, "id", t?.id ?: ""); return b.toString()
    }

    fun cards(ids: List<String>): String { val s = shown; return cards(ids.mapNotNull { s.byId[it] }, s).s.toString() }

    fun search(q: String, cat: String, limit: Int, f: Filter = Filter()): String {
        val s = if (f.bit != 0) known(shown) else shown; val terms = norm(q).split(' ').filter { it.isNotEmpty() }
        if (terms.isEmpty()) return "{\"total\":0,\"items\":[]}"
        var pool = if (cat.isNotEmpty()) s.byCat[cat] ?: emptyList() else s.titles
        if (f.any) { val w = seenNow(); pool = pool.filter { f.ok(it, w) } }
        var hits = match(pool, terms); var fixed: String? = null
        if (hits.isEmpty()) {
            val t2 = terms.map { t -> if (t.length < 4 || t in s.words) t else closest(t, s.words) ?: t }
            if (t2 != terms) { hits = match(pool, t2); if (hits.isNotEmpty()) fixed = t2.joinToString(" ") }
        }
        val l = unique(hits.sortedWith(compareByDescending<Pair<Double, Title>> { it.first }.thenByDescending { it.second.year }).map { it.second }, Int.MAX_VALUE)
        val b = StringBuilder(); Json.obj(b, "total", l.size, "fixed", fixed, "items", cards(l.take(limit), s)); return b.toString()
    }

    private fun match(pool: List<Title>, terms: List<String>): List<Pair<Double, Title>> {
        val phrase = terms.joinToString(" "); val glued = terms.joinToString(""); val out = ArrayList<Pair<Double, Title>>()
        for (i in pool) {
            var s = 0.0; var ok = true
            for (t in terms) {
                if (i.words.contains(t)) s += 3 else if (i.words.any { it.startsWith(t) }) s += 2
                else if (t.length > 2 && i.key.contains(t)) s += 1 else if (t.length == 4 && i.year.toString() == t) s += 2 else { ok = false; break }
            }
            if (!ok) { if (glued.length > 3 && i.twin.startsWith(glued)) s = 2.0 else continue }
            s += if (i.key == phrase) 20 else if (i.key.startsWith("$phrase ")) 8 else if (i.key.startsWith(phrase)) 6 else if (i.key.contains(phrase)) 3 else 0
            s -= i.words.size * 0.1; if (i.poster.isEmpty()) s -= 1; if (i.cat == "tutorial") s -= 4
            out.add(Pair(s, i))
        }
        return out
    }

    private fun closest(t: String, words: Set<String>): String? {
        val most = if (t.length > 6) 2 else 1; var best: String? = null; var bd = most + 1.0
        for (w in words) { if (abs(w.length - t.length) > most) continue; val d = distance(t, w, bd) - (if (w[0] == t[0]) 0.0 else -0.5); if (d < bd) { bd = d; best = w } }
        return best
    }
    private fun distance(a: String, b: String, limit: Double): Double {
        var p = IntArray(b.length + 1) { it }; var pp = p
        for (i in 1..a.length) {
            val c = IntArray(b.length + 1); c[0] = i; var low = i
            for (j in 1..b.length) {
                c[j] = min(min(p[j] + 1, c[j - 1] + 1), p[j - 1] + (if (a[i - 1] == b[j - 1]) 0 else 1))
                if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) c[j] = min(c[j], pp[j - 2] + 1)
                if (c[j] < low) low = c[j]
            }
            if (low > limit) return 99.0
            pp = p; p = c
        }
        return p[b.length].toDouble()
    }

    fun best(t: Title): String {
        val part = Regex("\\b(cd|part|disc)[\\s._-]*\\d", RegexOption.IGNORE_CASE)
        if (t.show || t.files.size == 1 || t.files.any { part.containsMatchIn(it.name) }) return t.files[0].id
        return t.files.sortedWith(compareByDescending<Video> { it.res }.thenByDescending { it.size })[0].id
    }

    fun item(id: String): String? {
        val s = shown; val i = s.byId[id] ?: return null; val d = detail(id) ?: return null
        val groups = ArrayList<Pair<String, ArrayList<Video>>>()
        for (f in d.files) { if (groups.isEmpty() || groups.last().first != f.group) groups.add(Pair(f.group, ArrayList())); groups.last().second.add(f) }
        val like = unique(s.byCat[i.cat]!!.filter { it.id != id && it.sub == i.sub && it.poster.isNotEmpty() }.sortedWith(compareBy<Title> { abs(it.year - i.year) }.thenByDescending { it.added }), 18)
        val b = StringBuilder()
        card(b, i, s, "noload", (i.host.startsWith("@") && Servers.find(i.host.substring(1))?.save == false).takeIf { it }, "sub", i.sub, "best", best(d), "groups", Json.arr(groups) { x, g -> Json.obj(x, "name", g.first, "files", Json.arr(g.second) { y, f ->
            Json.obj(y, "id", f.id, "label", f.label, "name", f.name, "ep", f.ep, "res", if (f.res > 0) f.res else i.res, "size", f.size, "ext", f.name.substringAfterLast('.').lowercase()) }) },
            "also", cards(if (s.twins[i.twin]!! > 1) s.titles.filter { it.twin == i.twin && it.id != id } else emptyList(), s), "like", cards(like, s))
        return b.toString()
    }
}
