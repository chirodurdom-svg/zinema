package app.porda

import java.io.File
import java.io.IOException
import java.io.InputStream

/**
 * Which genres each film and series has. Most come packed in the app (tools/genres.mjs asks TMDB for them);
 * what was uploaded later is asked for a few at a time and kept on the phone.
 */
class Genres(private val file: File, private val shipped: () -> InputStream? = { null }) {
    class Kind(val id: Int, val name: String)
    companion object {
        /** The place in this list is the bit in the files: only add at the end. The ids are TMDB's. */
        val ALL = listOf(Kind(28, "Action"), Kind(12, "Adventure"), Kind(16, "Animation"), Kind(35, "Comedy"), Kind(80, "Crime"), Kind(99, "Documentary"), Kind(18, "Drama"), Kind(10751, "Family"), Kind(14, "Fantasy"), Kind(36, "History"),
            Kind(27, "Horror"), Kind(10402, "Music"), Kind(9648, "Mystery"), Kind(10749, "Romance"), Kind(878, "Science Fiction"), Kind(53, "Thriller"), Kind(10752, "War"), Kind(37, "Western"), Kind(10764, "Reality"), Kind(10767, "Talk and News"))
        /** Series have some genres of their own, which are two in one. */
        private val TV = mapOf(10759 to listOf(28, 12), 10762 to listOf(10751), 10763 to listOf(10767), 10765 to listOf(878, 14), 10766 to listOf(18), 10768 to listOf(10752))
        fun bit(id: Int): Int = ALL.indexOfFirst { it.id == id }.let { if (it < 0) 0 else 1 shl it }
        fun mask(ids: List<Int>): Int = ids.flatMap { TV[it] ?: listOf(it) }.fold(0) { m, i -> m or bit(i) }
        fun key(t: Title) = t.twin + if (t.show) "s" else ""
        private fun hash(s: String): Long { var h = -3750763034362895579L; for (c in s) { h = (h xor c.code.toLong()) * 1099511628211L }; return h }
        private val ANIMATION = bit(16); private val DOCUMENTARY = bit(99)
    }
    // Two plain arrays instead of a map: thirty thousand entries in 400 kB.
    private var keys = LongArray(0); private var masks = IntArray(0); private var ready = false
    private val later = HashMap<Long, Int>()

    @Synchronized private fun load() {
        if (ready) return; ready = true
        val l = ArrayList<Pair<Long, Int>>()
        fun read(i: InputStream, put: (Long, Int) -> Unit) = i.bufferedReader().useLines { x -> for (s in x) { val t = s.indexOf('\t'); if (t > 0) s.substring(t + 1).toIntOrNull(36)?.let { put(hash(s.substring(0, t)), it) } } }
        try { shipped()?.let { read(it) { k, m -> l.add(Pair(k, m)) } } } catch (e: IOException) { }
        l.sortBy { it.first }; keys = LongArray(l.size) { l[it].first }; masks = IntArray(l.size) { l[it].second }
        try { if (file.exists()) read(file.inputStream()) { k, m -> later[k] = m } } catch (e: IOException) { }
    }
    /** @return null when nobody has asked yet */
    @Synchronized fun of(t: Title): Int? { load(); val h = hash(key(t)); return later[h] ?: keys.binarySearch(h).let { if (it >= 0) masks[it] else null } }
    /** The genres of a title together with what its section says about it. */
    fun full(t: Title): Int = (of(t) ?: 0) or (if (t.cat == "documentary") DOCUMENTARY else if (t.cat.startsWith("animation")) ANIMATION else 0)
    @Synchronized fun add(t: Title, mask: Int) { load(); later[hash(key(t))] = mask; try { file.appendText(key(t) + "\t" + mask.toString(36) + "\n") } catch (e: IOException) { } }

    /** What another server says about its own titles; nothing that is known already is changed. */
    @Synchronized fun learn(l: List<Pair<Title, Int>>) { load(); val b = StringBuilder(); for ((t, m) in l) if (m != 0 && (of(t) ?: 0) == 0) { later[hash(key(t))] = m; b.append(key(t)).append('\t').append(m.toString(36)).append('\n') }; if (b.isNotEmpty()) try { file.appendText(b.toString()) } catch (e: IOException) { } }

    /** Asks for the newest titles that have none yet. @return how many were answered */
    fun fill(titles: List<Title>, most: Int, ask: (Title) -> Int): Int {
        var n = 0; val seen = HashSet<String>()
        for (t in titles.filter { it.cat != "tutorial" && it.cat != "wrestling" && of(it) == null }.sortedByDescending { it.added }) {
            if (n >= most) break; if (!seen.add(key(t))) continue
            try { add(t, ask(t)) } catch (e: Exception) { break }   // no internet: another time
            n++
        }
        return n
    }
}
