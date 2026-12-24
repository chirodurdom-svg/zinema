package app.porda

import android.app.Application
import android.app.UiModeManager
import android.content.Context
import android.content.res.Configuration
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

class App : Application() {
    lateinit var library: Library; private set
    lateinit var store: Store; private set
    lateinit var settings: Settings; private set
    lateinit var downloads: Downloads; private set
    lateinit var updates: Updates; private set
    lateinit var profiles: Profiles; private set
    lateinit var gate: Gate; private set
    lateinit var about: About; private set
    lateinit var genres: Genres; private set
    val ready = CountDownLatch(1)
    val isTv: Boolean by lazy { (getSystemService(Context.UI_MODE_SERVICE) as UiModeManager).currentModeType == Configuration.UI_MODE_TYPE_TELEVISION || packageManager.hasSystemFeature("android.software.leanback") }
    val version: String by lazy { try { packageManager.getPackageInfo(packageName, 0).versionName ?: "" } catch (e: Exception) { "" } }
    lateinit var health: Health; private set

    override fun onCreate() {
        super.onCreate()
        health = Health(this)
        val usual = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            health.caught(t, e)
            usual?.uncaughtException(t, e)
        }
        settings = Settings(this); profiles = Profiles(this, settings); settings.who = profiles.current.id
        store = Store(filesDir, settings.who)
        gate = Gate(this); about = About(File(cacheDir, "about2"), { settings["tmdb"].ifEmpty { getString(R.string.tmdb) } })
        downloads = Downloads(this)
        updates = Updates(this)
        library = Library(File(filesDir, "library"), name = getString(R.string.app_name), snapshot = { (assets.list("library") ?: emptyArray()).map { n -> Pair(n, { assets.open("library/$n") }) } })
        genres = Genres(File(filesDir, "genres.tsv")) { try { assets.open("genres.tsv") } catch (e: java.io.IOException) { null } }; library.genres = genres
        library.plays = { store.plays(it) }; library.watched = { store.watched() }; library.hideWatched = { settings.on("hidewatched") }; library.only = profiles.sections()
        Episodes.plan(this)
        thread(name = "library") { try { library.load() } finally { ready.countDown() } }
    }

    /** Another person, or other rules for the kids profile: everything personal is read again. */
    fun applyProfile() { settings.who = profiles.current.id; store.use(settings.who); library.only = profiles.sections(); library.played() }

    /** Looks for new uploads, at most once in ten minutes unless asked. */
    fun refresh(force: Boolean = false) {
        if (library.syncing || (!force && System.currentTimeMillis() - library.lastSync < 10 * 60_000)) return
        thread(name = "sync", priority = Thread.MIN_PRIORITY) { ready.await(60, TimeUnit.SECONDS); health.mark("sync"); try { val new = library.sync(force); health.mark("sync done, changed $new ${library.error}"); if (library.error.isEmpty()) Episodes.check(this); if (genres.fill(library.state.titles, 40) { about.genres(it) } > 0) library.learned() } catch (e: Throwable) { health.mark("sync failed $e") } }
    }
}

val Context.app: App get() = applicationContext as App
