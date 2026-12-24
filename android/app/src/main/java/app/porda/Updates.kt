package app.porda

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlin.concurrent.thread

/** Looks for a newer version among the releases on GitHub, fetches it and hands it to Android to install. Android itself refuses a file that was not signed with the same key. */
class Updates(private val context: Context) {
    companion object { const val HOME = "https://github.com/chirodurdom-svg/zinema/releases/latest/download/" }
    @Volatile private var state = "idle"; @Volatile private var error = ""; @Volatile private var progress = 0
    @Volatile private var name = ""; @Volatile private var file = ""; @Volatile private var sum = ""; @Volatile private var size = 0L
    private val target = File(context.cacheDir, "update/Zinema.apk")
    private val prefs = context.getSharedPreferences("updates", Context.MODE_PRIVATE)
    /** Told when a newer version was found by itself. */
    @Volatile var found: (() -> Unit)? = null
    private val mine: Long get() = context.packageManager.getPackageInfo(context.packageName, 0).let { if (Build.VERSION.SDK_INT >= 28) it.longVersionCode else @Suppress("DEPRECATION") it.versionCode.toLong() }

    fun json(): String = JSONObject().put("state", state).put("name", name).put("error", error).put("progress", progress).put("size", size).toString()

    /** When the app opens: at most twice a day, and silent when there is no internet. */
    fun auto() {
        if (!context.app.settings.on("autoupdate") || state != "idle" || System.currentTimeMillis() - prefs.getLong("asked", 0) < 12 * 3_600_000L) return
        thread(name = "update") { check(); if (state == "available") found?.invoke() else if (state == "failed") state = "idle" }
    }
    /** The row in Settings: checks, downloads or installs, whatever comes next. */
    fun next() { when (state) { "checking", "loading" -> {}; "available" -> thread(name = "update") { load() }; "ready" -> install(); else -> thread(name = "update") { check() } } }

    private fun check() {
        state = "checking"
        try {
            val c = Net.open(HOME + "version.json", 15000); val j = try { if (c.responseCode != 200) throw IOException("answer ${c.responseCode}"); JSONObject(c.inputStream.bufferedReader().use { it.readText() }) } finally { c.disconnect() }
            prefs.edit().putLong("asked", System.currentTimeMillis()).apply()
            if (j.getLong("code") <= mine) { state = "none"; target.delete(); return }
            val a = j.getJSONObject(if (Build.VERSION.SDK_INT >= 23 && android.os.Process.is64Bit()) "arm64" else "arm")
            name = j.getString("name"); file = a.getString("file"); sum = a.getString("sha256"); size = a.getLong("size")
            if (!file.matches(Regex("[A-Za-z0-9.-]+\\.apk"))) throw IOException("bad name")
            state = if (target.length() == size && hash() == sum) "ready" else "available"
        } catch (e: Exception) { error = "Could not reach GitHub. Is the internet on?"; state = "failed" }
    }

    private fun load() {
        state = "loading"; progress = 0
        try {
            target.parentFile!!.mkdirs(); val c = Net.open(HOME + file, 30000)
            try {
                if (c.responseCode != 200) throw IOException("answer ${c.responseCode}")
                c.inputStream.use { i -> target.outputStream().use { o -> val b = ByteArray(65536); var n = 0L; while (true) { val k = i.read(b); if (k < 0) break; o.write(b, 0, k); n += k; if (size > 0) progress = (n * 100 / size).toInt().coerceAtMost(100) } } }
            } finally { c.disconnect() }
            if (hash() != sum) { target.delete(); throw IOException("damaged") }
            state = "ready"; install()
        } catch (e: Exception) { error = "The download did not finish. Try again."; state = "failed" }
    }
    private fun hash(): String { val d = MessageDigest.getInstance("SHA-256"); target.inputStream().use { i -> val b = ByteArray(65536); while (true) { val k = i.read(b); if (k < 0) break; d.update(b, 0, k) } }; return d.digest().joinToString("") { "%02x".format(it) } }

    private fun install() {
        try {
            val u = FileProvider.getUriForFile(context, context.packageName + ".files", target)
            context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(u, "application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) { error = "Android did not open the installer."; state = "failed" }
    }
}
