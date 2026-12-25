package app.porda

import java.net.URLDecoder
import java.security.MessageDigest
import java.text.Normalizer

/** Turns the raw file list of a media server into titles. Same rules as lib/parse.mjs of the website. */

class Remote(val href: String, val time: Long, val size: Long)

class Category(val key: String, val label: String, val group: String, val depth: Int)

class Sub(val name: String, val href: String)

class Video(val id: String, val href: String, val name: String, val label: String, val ep: Int?, val group: String, val res: Int, val size: Long, val subs: List<Sub>)

class Title(
    val id: String, val cat: String, val host: String, val title: String, val year: Int, val end: Int, val rank: Int, val show: Boolean,
    val sub: String, val res: Int, val cam: Boolean, val audio: String, var added: Long, val poster: String, val n: Int, val seasons: Int,
    /** Folder of the title, or the video itself when it lies loose in a year folder. */
    val dir: String,
) {
    var files: List<Video> = emptyList()
    /** See [Genres]; -1 until it was looked up. */
    @Volatile var genre = -1
    val key: String = norm(title)
    val words: List<String> = key.split(' ')
    val twin: String = key.replace(" ", "") + "|" + year
}

object Parse {
    private val VIDEO = Regex("\\.(mkv|mp4|avi|m4v|webm|flv|wmv|mpe?g|vob|divx|rmvb|mov|ts|3gp|dat)$", RegexOption.IGNORE_CASE)
    private val IMAGE = Regex("\\.(jpe?g|png|jfif|webp|gif)$", RegexOption.IGNORE_CASE)
    private val SUBFILE = Regex("\\.(srt|vtt|ass)$", RegexOption.IGNORE_CASE)
    private val PART_DIR = Regex("^(season|series|specials?|extras?|ova|disc|disk|dvd|cd|part|vol(ume)?|s)[\\s._-]*\\d*\\b", RegexOption.IGNORE_CASE)
    private val CAM = Regex("\\b(hd-?tc|hd-?cam|hd-?ts|cam-?rip|s-?cam|p-?dvd|pre-?dvd|dvd-?scr|telesync)\\b", RegexOption.IGNORE_CASE)
    private val SAMPLE = Regex("\\b(sample|trailer)\\b", RegexOption.IGNORE_CASE)
    private val YEAR_DIR = Regex("^\\(?(19|20)\\d\\d\\)?")
    private val LANG_DIR = Regex("\\b(language|movies?)$", RegexOption.IGNORE_CASE)
    private val BUCKET = Regex("^(anime-)?tv series\\b", RegexOption.IGNORE_CASE)
    private val COLLECTION = Regex("collection|trilogy", RegexOption.IGNORE_CASE)
    private val POSTER = Regex("^a.*L_?\\.", RegexOption.IGNORE_CASE)
    private val SHOWISH = Regex("season|series", RegexOption.IGNORE_CASE)
    private val AUDIO = Regex("\\b(Dual|Multi) Audio\\b|Hindi Dubbed|English Dubbed", RegexOption.IGNORE_CASE)
    private val EXTRA = Regex("\\b(extras?|specials?|ova|bonus|nc(op|ed))\\b", RegexOption.IGNORE_CASE)
    private val RES = Regex("\\b(2160|1080|720|576|480)p", RegexOption.IGNORE_CASE)
    private val K4 = Regex("\\b4k\\b", RegexOption.IGNORE_CASE)
    private val EXT = Regex("\\.[^.]+$")
    private val DOTS = Regex("[._]+")
    private val SPACES = Regex("\\s+")
    private val WRESTLE = Regex("wwe|aew", RegexOption.IGNORE_CASE)

    private class Known(re: String, val c: Category) { val re = Regex(re, RegexOption.IGNORE_CASE) }
    private fun k(re: String, key: String, label: String, group: String, depth: Int = 0) = Known(re, Category(key, label, group, depth))
    private val KNOWN = listOf(
        k("^English Movies \\(1080p\\)$", "english-1080p", "English 1080p", "Movies"),
        k("^English Movies$", "english", "English", "Movies"),
        k("^Hindi Movies$", "hindi", "Hindi", "Movies"),
        k("^Hindi Dubbed$", "south-hindi", "South Hindi Dubbed", "Movies"),
        k("^South Movies$", "south", "South Indian", "Movies"),
        k("^Kolkata Bangla", "bangla", "Kolkata Bangla", "Movies"),
        k("^Foreign Language", "foreign", "Foreign Language", "Movies"),
        k("^Animation Movies$", "animation", "Animation", "Movies"),
        k("^Animation Movies \\(1080p\\)$", "animation-1080p", "Animation 1080p", "Movies"),
        k("^IMDb", "imdb", "IMDb Top 250", "Movies"),
        k("^3D Movies", "3d", "3D Movies", "Movies"),
        k("^TV-WEB", "tv", "TV & Web Series", "Series", 2),
        k("^KOREAN", "korean", "Korean Series", "Series", 1),
        k("^Anime", "anime", "Anime & Cartoon", "Series", 2),
        k("^Documentary", "documentary", "Documentary", "More", 1),
        k("^WWE", "wrestling", "Wrestling", "More", 2),
        k("^Awards", "shows", "Awards & TV Shows", "More", 2),
        k("^Tutorial", "tutorial", "Tutorials", "More", 1),
    )
    fun order(key: String): Int = KNOWN.indexOfFirst { it.c.key == key }.let { if (it < 0) 99 else it }
    fun isSplit(folder: String) = folder.equals("SOUTH INDIAN MOVIES", true)

    fun category(folder: String): Category = KNOWN.firstOrNull { it.re.containsMatchIn(folder) }?.c
        ?: Category(folder.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').ifEmpty { hash(folder) }, folder, "Movies", 0)

    fun decode(s: String): String = if (s.indexOf('%') < 0) s else try { URLDecoder.decode(s.replace("+", "%2B"), "UTF-8") } catch (e: Exception) { s }

    class Name(val title: String, val year: Int, val end: Int, val rank: Int)
    private val RANK = Regex("^(\\d{1,3})\\.\\s+(?=\\S)|^(\\d{2})\\s-\\s+")
    private val YEARS = Regex("[(\\[]\\s*[^()\\[\\]]*?((?:19|20)\\d\\d)\\b\\s*(?:[–-]\\s*((?:19|20)\\d\\d)?)?[^()\\[\\]]*[)\\]]")
    private val YEAR_END = Regex("[(\\[\\s-]((?:19|20)\\d\\d)[)\\]]?\\s*(?:\\d+p.*)?$")
    private val YEAR_MID = Regex("[\\s._]((?:19|20)\\d\\d)(?=[\\s._]|$)")
    private val BRACKETS = Regex("[\\[(][^\\])]*[\\])]")
    private val RES_TAIL = Regex("\\b(2160|1080|720|576|480)p\\b.*$", RegexOption.IGNORE_CASE)
    private val HASH_START = Regex("^#\\s*")
    private val JUNK_END = Regex("[\\s\\-–.(\\[]+$")

    fun name(raw: String): Name {
        var n = raw.trim()
        var rank = 0
        RANK.find(n)?.let { m -> rank = (m.groupValues[1] + m.groupValues[2]).toInt(); n = n.substring(m.value.length) }
        var title = n; var year = 0; var end = 0
        val m = YEARS.find(n)
        if (m != null) {
            year = m.groupValues[1].toInt(); end = m.groupValues[2].toIntOrNull() ?: 0
            title = if (m.range.first > 0) n.substring(0, m.range.first) else n.substring(m.value.length)
        } else {
            val e = YEAR_END.find(n)
            if (e != null) { year = e.groupValues[1].toInt(); title = n.substring(0, n.lastIndexOf(e.groupValues[1])) }
            else YEAR_MID.find(n)?.let { y -> year = y.groupValues[1].toInt(); title = n.substring(0, y.range.first) }
        }
        title = title.replace(BRACKETS, " ").replace(RES_TAIL, " ").replace(HASH_START, "").replace(SPACES, " ").replace(JUNK_END, "").trim().ifEmpty { n }
        return Name(title, year, end, rank)
    }

    /** A cinema recording, and what the name says about its languages. */
    fun traits(name: String): Pair<Boolean, String> = Pair(CAM.containsMatchIn(name), AUDIO.find(name)?.value ?: "")

    fun res(s: String): Int = RES.find(s)?.groupValues?.get(1)?.toInt() ?: if (K4.containsMatchIn(s)) 2160 else 0

    private val B1 = Regex("^(Anime-)?TV Series\\s*", RegexOption.IGNORE_CASE)
    private val B2 = Regex("[★♥♦♣♠#]")
    private val B3 = Regex("^\\((.+?)\\)")
    private val B4 = Regex("\\s*1080p\\b", RegexOption.IGNORE_CASE)
    private fun bucket(s: String): String {
        var t = s.replace(B1, "").replace(B2, "")
        B3.find(t)?.let { t = it.groupValues[1] + t.substring(it.value.length) }
        return t.replace(B4, "").replace(SPACES, " ").trim().ifEmpty { s }
    }

    private val EP1 = Regex("\\bS(\\d{1,2})[\\s._-]*E(\\d{1,4})(?:[\\s._-]*E(\\d{1,4})\\b)?", RegexOption.IGNORE_CASE)
    private val EP2 = Regex("\\b(\\d{1,2})x(\\d{2,3})\\b")
    private val L1 = Regex("^\\[[^\\]]*\\]\\s*")
    private val L2 = Regex("\\s*[\\[(]?\\b(2160|1080|720|576|480)p\\b.*$", RegexOption.IGNORE_CASE)
    private val L3 = Regex("\\b(WEB-?(HD|DL|Rip)|BluRay|BRRip|HDTV|DVDRip|x26[45]|HEVC)\\b.*$", RegexOption.IGNORE_CASE)
    private val L4 = Regex("[\\s\\-\\[(]+$")
    private fun label(file: String): Pair<String, Int?> {
        val base = file.replace(EXT, "")
        val m = EP1.find(base) ?: EP2.find(base)
        val pretty = base.replace(L1, "").replace(DOTS, " ").replace(L2, "").replace(L3, "").replace(SPACES, " ").replace(L4, "").trim().ifEmpty { base }
        return Pair(pretty, m?.groupValues?.get(2)?.toIntOrNull())
    }

    private val SEASON = Regex("\\b(?:season|series)\\s*0*(\\d{1,2})\\b", RegexOption.IGNORE_CASE)
    private val NUMBERS = listOf(Regex("\\b(?:ep|episode|e)[\\s._-]*0*(\\d{1,4})\\b", RegexOption.IGNORE_CASE), Regex("\\s-\\s*0*(\\d{1,4})(?:v\\d)?(?=\\s|$|\\[|\\()"), Regex("^0*(\\d{1,3})(?=\\s|$)"), Regex("\\s0*(\\d{1,3})$"))
    /** Sections where a bare number in a file name is an episode. */
    private val COUNTED = setOf("tv", "korean", "anime")
    /** "Season 1 Episode 2" instead of the name of the series again and again. The same rules are in lib/parse.mjs. */
    private fun episodes(cat: Category, title: String, l: List<Video>): List<Video> {
        class N(val season: Int?, val ep: String?, val sure: Boolean)
        val ns = l.map { f ->
            val base = f.name.replace(EXT, ""); val m = EP1.find(base) ?: EP2.find(base); val season = SEASON.find(f.group)?.groupValues?.get(1)?.toInt() ?: m?.groupValues?.get(1)?.toInt()
            if (EXTRA.containsMatchIn(f.group)) N(null, null, false)
            else if (m != null) { val to = m.groupValues.getOrNull(3).orEmpty(); N(season, m.groupValues[2].toInt().toString() + if (to.isEmpty()) "" else "-" + to.toInt(), true) }
            else N(season, if (cat.key in COUNTED) NUMBERS.firstNotNullOfOrNull { it.find(f.label) }?.groupValues?.get(1)?.toInt()?.toString() else null, false)
        }
        val same = HashMap<String, Int>(); l.forEachIndexed { i, f -> if (!ns[i].sure && ns[i].ep != null) { val k = f.group + "|" + ns[i].ep + "|" + f.res; same[k] = (same[k] ?: 0) + 1 } }
        val again = Regex("^" + title.split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }.joinToString("[^\\p{L}\\p{N}]+") { Regex.escape(it) } + "[^\\p{L}\\p{N}]*", RegexOption.IGNORE_CASE)
        return l.mapIndexed { i, f ->
            val n = ns[i]; val text = if (n.ep != null && (n.sure || same[f.group + "|" + n.ep + "|" + f.res] == 1)) (if (n.season != null) "Season ${n.season} " else "") + "Episode ${n.ep}" else f.label.replace(again, "").ifEmpty { f.label }
            Video(f.id, f.href, f.name, text, n.ep?.substringBefore('-')?.toInt() ?: f.ep, f.group, f.res, f.size, f.subs)
        }
    }
    private val PAREN = Regex("\\([^)]*\\)")
    /** An episode with its folder, without saying the season twice. */
    fun full(group: String, label: String): String = if (group.isEmpty()) label else if (label.startsWith("Season ")) label + (PAREN.find(group)?.let { " " + it.value } ?: "") else "$group, $label"

    private val YT = Regex("[(\\[]?(19|20)\\d\\d[)\\]]?|\\d{3,4}p|&|before", RegexOption.IGNORE_CASE)
    private fun hasText(s: String) = s.replace(YT, "").trim().length > 2

    private class F(val name: String, val href: String, val size: Long, val time: Long, val dir: String, val rel: String) { val extra = if (rel.isNotEmpty() && EXTRA.containsMatchIn(rel)) 1 else 0 }
    private class G(val key: String, val dir: List<String>, val loose: Boolean, val name: String, val href: String) { val files = ArrayList<F>(2) }

    /** @param full also describe every single file; the sync only needs the titles. */
    fun build(cat: Category, host: String, root: String, files: List<Remote>, full: Boolean = false): List<Title> {
        val groups = LinkedHashMap<String, G>()
        val images = HashMap<String, ArrayList<Pair<String, String>>>()
        val subs = HashMap<String, ArrayList<Sub>>()
        for (f in files) {
            if (!f.href.startsWith(root)) continue
            val raw = f.href.substring(root.length).split('/')
            val parts = raw.map { decode(it) }.toMutableList()
            val name = parts.removeAt(parts.size - 1)
            val where = parts.joinToString("/")
            if (IMAGE.containsMatchIn(name)) { images.getOrPut(where) { ArrayList(2) }.add(Pair(name, f.href)); continue }
            if (SUBFILE.containsMatchIn(name)) { if (full) subs.getOrPut(where) { ArrayList(2) }.add(Sub(name, f.href)); continue }
            if (!VIDEO.containsMatchIn(name)) continue
            if (f.size < 120_000_000 && SAMPLE.containsMatchIn(name)) continue
            var depth: Int
            if (cat.depth > 0) depth = minOf(cat.depth, parts.size)
            else { depth = parts.size; while (depth > 1 && PART_DIR.containsMatchIn(parts[depth - 1])) depth-- }
            val loose = depth == 0 || (depth == 1 && cat.depth == 0 && YEAR_DIR.containsMatchIn(parts[0]) && !hasText(parts[0])) ||
                (depth == 1 && cat.depth == 0 && LANG_DIR.containsMatchIn(parts[0])) || (cat.depth == 2 && parts.size == 1 && BUCKET.containsMatchIn(parts[0]))
            val dir = parts.subList(0, depth)
            val key = if (loose) (parts + name).joinToString("/") else dir.joinToString("/")
            val g = groups.getOrPut(key) {
                G(key, if (loose) parts else dir, loose, if (loose) name.replace(EXT, "").replace(DOTS, " ") else dir[depth - 1],
                    if (loose) f.href else root + raw.subList(0, depth).joinToString("/") + "/")
            }
            g.files.add(F(name, f.href, f.size, f.time, where, if (loose) "" else parts.subList(depth, parts.size).joinToString(" / ")))
        }
        val out = ArrayList<Title>(groups.size)
        for (g in groups.values) {
            val p = name(g.name)
            g.files.sortWith { a, b -> (a.extra - b.extra).let { x -> if (x != 0) x else natural(a.rel, b.rel).let { y -> if (y != 0) y else natural(a.name, b.name) } } }
            var pics: List<Pair<String, String>> = if (g.loose) emptyList() else images[g.dir.joinToString("/")] ?: emptyList()
            if (pics.isEmpty() && !g.loose) pics = images[g.files[0].dir] ?: emptyList()
            if (pics.isEmpty() && !g.loose && g.dir.size > 1 && COLLECTION.containsMatchIn(g.dir[g.dir.size - 2])) pics = images[g.dir.subList(0, g.dir.size - 1).joinToString("/")] ?: emptyList()
            val pic = pics.firstOrNull { POSTER.containsMatchIn(it.first) } ?: pics.firstOrNull { it.first.startsWith("a", true) } ?: pics.firstOrNull()
            var title = p.title
            if (cat.key == "wrestling" && !WRESTLE.containsMatchIn(title)) title = (if (g.dir.isNotEmpty() && g.dir[0].contains("aew", true)) "AEW " else "WWE ") + title
            var res = res(g.name); var added = 0L; var cam = CAM.containsMatchIn(g.name)
            for (f in g.files) {
                val q = res(f.name); if (q > res) res = q
                if (f.time > added) added = f.time
                if (!cam && g.files.size < 4 && CAM.containsMatchIn(f.name)) cam = true
            }
            val t = Title(
                hash(host + root + g.key), cat.key, host, title, p.year, p.end, p.rank,
                cat.depth > 0 && (g.files.size > 1 || SHOWISH.containsMatchIn(g.name + g.files[0].rel)),
                if (g.dir.size > (if (g.loose) 0 else 1)) bucket(g.dir[0]) else "",
                res, cam, AUDIO.find(g.name)?.value ?: "", added, pic?.second ?: "", g.files.size, g.files.map { it.rel }.distinct().size, g.href,
            )
            if (full) t.files = g.files.map { f ->
                val (label, ep) = label(f.name); val base = f.name.replace(EXT, "")
                Video(hash(host + f.href), f.href, f.name, label, ep, f.rel, res(f.name), f.size, (subs[f.dir] ?: emptyList<Sub>()).filter { g.files.size == 1 || it.name.startsWith(base) })
            }.let { l -> if (t.show) episodes(cat, t.title, l) else l }
            out.add(t)
        }
        return out
    }

    /** Orders "Episode 2" before "Episode 10". */
    fun natural(a: String, b: String): Int {
        var i = 0; var j = 0
        while (i < a.length && j < b.length) {
            val x = a[i]; val y = b[j]
            if (x in '0'..'9' && y in '0'..'9') {
                while (i < a.length && a[i] == '0') i++
                while (j < b.length && b[j] == '0') j++
                val si = i; val sj = j
                while (i < a.length && a[i] in '0'..'9') i++
                while (j < b.length && b[j] in '0'..'9') j++
                if (i - si != j - sj) return (i - si) - (j - sj)
                for (k in 0 until i - si) { val d = a[si + k] - b[sj + k]; if (d != 0) return d }
            } else {
                val d = x.lowercaseChar().compareTo(y.lowercaseChar()); if (d != 0) return d
                i++; j++
            }
        }
        return (a.length - i) - (b.length - j)
    }
}

private val sha = object : ThreadLocal<MessageDigest>() { override fun initialValue(): MessageDigest = MessageDigest.getInstance("SHA-1") }
private const val B64 = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
/** First 11 characters of the url-safe base64 of the SHA-1, the same ids the website uses. */
fun hash(s: String): String {
    val d = sha.get()!!.digest(s.toByteArray(Charsets.UTF_8))
    val o = StringBuilder(12); var i = 0
    while (o.length < 11) {
        val v = ((d[i].toInt() and 255) shl 16) or ((d[i + 1].toInt() and 255) shl 8) or (d[i + 2].toInt() and 255); i += 3
        o.append(B64[v shr 18]).append(B64[(v shr 12) and 63]).append(B64[(v shr 6) and 63]).append(B64[v and 63])
    }
    o.setLength(11)
    return o.toString()
}

fun norm(s: String): String {
    val src = if (s.all { it.code < 128 }) s else Normalizer.normalize(s, Normalizer.Form.NFKD)
    val o = StringBuilder(src.length + 4); var gap = false
    fun put(c: Char) { if (gap && o.isNotEmpty()) o.append(' '); gap = false; o.append(c) }
    for (c in src) when {
        c in '\u0300'..'\u036f' || c == '\'' || c == '’' || c == '`' || c == '.' -> {}
        c == '&' -> { gap = true; put('a'); put('n'); put('d'); gap = true }
        c.isLetterOrDigit() -> for (l in c.lowercase()) put(l)
        else -> gap = true
    }
    return o.toString()
}
