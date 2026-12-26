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
    /** This is the app for old devices (the 32-bit one): it goes without the glass effect. */
    val old by lazy { applicationInfo.nativeLibraryDir?.endsWith("/arm") == true }
    lateinit var library: Library; private set
    lateinit var store: Store; private set
    lateinit var settings: Settings; private set
    lateinit var downloads: Downloads; private set
    lateinit var updates: Updates; private set
    lateinit var profiles: Profiles; private set
    lateinit var gate: Gate; private set
    lateinit var about: About; private set
    lateinit var genres: Genres; private set
    lateinit var servers: Servers; private set
    @Volatile var ready = CountDownLatch(1); private set
    private var reader: Emby? = null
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
        servers = Servers(File(filesDir, "servers.json")); gate = Gate(this); about = About(File(cacheDir, "about2"), emby = { reader }, key = { settings["tmdb"].ifEmpty { getString(R.string.tmdb) } })
        downloads = Downloads(this)
        updates = Updates(this)
        genres = Genres(File(filesDir, "genres.tsv")) { try { assets.open("genres.tsv") } catch (e: java.io.IOException) { null } }
        open(); Episodes.plan(this)
    }

    /** The library of the server in use. Each server keeps its own list on the phone. */
    private fun open() {
        val s = servers.current; val latch = CountDownLatch(1); ready = latch; reader = if (s.kind == "emby") Emby(s).also { it.device = servers.device; it.renewed = { x -> servers.put(x) } } else null
        val l = if (s.id == Servers.HOME) Library(File(filesDir, "library"), name = getString(R.string.app_name), snapshot = { (assets.list("library") ?: emptyArray()).map { n -> Pair(n, { assets.open("library/$n") }) } }) else Library(File(filesDir, "library-" + s.id), emby = reader, name = getString(R.string.app_name))
        l.serverName = s.name; l.howMany = { servers.all.size }; l.genres = genres
        l.plays = { store.plays(it) }; l.watched = { store.watched() }; l.hideWatched = { settings.on("hidewatched") }; l.only = profiles.sections()
        library = l; thread(name = "library") { try { l.load() } finally { latch.countDown() } }
    }
    /** Another server: the pages start again with its films. */
    fun useServer(id: String): Boolean { if (!servers.use(id)) return false; open(); refresh(true); return true }
    fun removeServer(id: String): Boolean { val was = servers.current.id == id; if (!servers.remove(id)) return false; File(filesDir, "library-$id").deleteRecursively(); if (was) open(); return true }

    /** Another person, or other rules for the kids profile: everything personal is read again. */
    fun applyProfile() { settings.who = profiles.current.id; store.use(settings.who); library.only = profiles.sections(); library.played() }

    /** Looks for new uploads, at most once in ten minutes unless asked. */
    fun refresh(force: Boolean = false) {
        if (library.syncing || (!force && System.currentTimeMillis() - library.lastSync < 10 * 60_000)) return
        thread(name = "sync", priority = Thread.MIN_PRIORITY) { ready.await(60, TimeUnit.SECONDS); health.mark("sync"); try { val new = library.sync(force); health.mark("sync done, changed $new ${library.error}"); if (library.error.isEmpty()) Episodes.check(this); if (genres.fill(library.state.titles, 40) { about.genres(it) } > 0) library.learned() } catch (e: Throwable) { health.mark("sync failed $e") } }
    }
}

val Context.app: App get() = applicationContext as App
