package app.porda

import org.json.JSONObject
import org.junit.Assume.assumeTrue
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/** Asks the real TMDB about films from the library, with the built-in key. Skipped when there is none. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = App::class)
class RatingTest {
    @Test fun realFilms() {
        val app = RuntimeEnvironment.getApplication() as App; assumeTrue(app.getString(R.string.tmdb).isNotEmpty())
        val lib = Library(File("src/main/assets/library")); lib.load(); val a = About(File(app.cacheDir, "live"), { app.getString(R.string.tmdb) }); assertTrue(a.test(), a.test().isEmpty())
        val named = listOf("Interstellar" to 2014, "Breaking Bad" to 2008, "Dhoom" to 2004, "Hotel Del Luna" to 2019, "Spirited Away" to 2001, "Final Space" to 2018).mapNotNull { (n, y) -> lib.state.titles.firstOrNull { it.title == n && it.year == y } }
        for (t in named) { val o = JSONObject(a.of(t)); println("${t.title} ${t.year}: ${o.opt("rating")} ${o.opt("genres")} by ${o.opt("by")}, ${o.optJSONArray("cast")?.length()} cast, story ${o.optString("story").length}") }
        for (c in listOf("english-1080p", "hindi", "south-hindi", "bangla", "tv", "korean", "anime")) { val l = lib.state.byCat[c]!!; val s = List(10) { l[it * (l.size / 10) + 3] }; println("$c: found ${s.count { a.of(it).length > 5 }} of ${s.size}") }
    }
}
