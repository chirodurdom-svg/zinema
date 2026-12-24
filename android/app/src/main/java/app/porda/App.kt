package app.porda

import android.app.Application
import android.app.UiModeManager
import android.content.Context
import android.content.res.Configuration
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

class App : Application() {
    lateinit var library: Library; private set
    lateinit var store: Store; private set
    lateinit var settings: Settings; private set
    lateinit var downloads: Downloads; private set
    lateinit var updates: Updates; private set
    val ready = CountDownLatch(1)
    val isTv: Boolean by lazy { (getSystemService(Context.UI_MODE_SERVICE) as UiModeManager).currentModeType == Configuration.UI_MODE_TYPE_TELEVISION || packageManager.hasSystemFeature("android.software.leanback") }
    val version: String by lazy { try { packageManager.getPackageInfo(packageName, 0).versionName ?: "" } catch (e: Exception) { "" } }
    val crashFile: File get() = File(filesDir, "crash.txt")

    override fun onCreate() {
        super.onCreate()
        val usual = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try { val w = StringWriter(); e.printStackTrace(PrintWriter(w)); crashFile.writeText("${getString(R.string.app_name)} $version, Android ${android.os.Build.VERSION.RELEASE}, ${android.os.Build.MODEL}\n$w".take(12000)) } catch (x: Throwable) { }
            usual?.uncaughtException(t, e)
        }
        store = Store(File(filesDir, "progress.json"))
        settings = Settings(this)
        downloads = Downloads(this)
        updates = Updates(this)
        library = Library(File(filesDir, "library"), name = getString(R.string.app_name), snapshot = { (assets.list("library") ?: emptyArray()).map { n -> Pair(n, { assets.open("library/$n") }) } })
        library.plays = { store.plays(it) }
        thread(name = "library") { try { library.load() } finally { ready.countDown() } }
    }

    /** Looks for new uploads, at most once in ten minutes unless asked. */
    fun refresh(force: Boolean = false) {
        if (library.syncing || (!force && System.currentTimeMillis() - library.lastSync < 10 * 60_000)) return
        thread(name = "sync", priority = Thread.MIN_PRIORITY) { ready.await(60, TimeUnit.SECONDS); try { library.sync(force) } catch (e: Exception) { } }
    }
}

val Context.app: App get() = applicationContext as App
