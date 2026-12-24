package app.porda

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import android.webkit.WebView
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Finds out why the app was closed, also when Android's own page or graphics engine broke and no Java error was seen, and steps down to safe drawing when that keeps happening. */
class Health(private val context: Context) {
    private val prefs = context.getSharedPreferences("health", Context.MODE_PRIVATE)
    private val crash = File(context.filesDir, "crash.txt"); private val trail = File(context.filesDir, "trail.txt"); private val before = File(context.filesDir, "trail-before.txt")
    /** What happened last time, or empty. Read once, at the start. */
    val report: String
    /** Pages are drawn without the graphics chip: slower, but it cannot be brought down by its driver. */
    val safe: Boolean get() = prefs.getBoolean("safe", false)

    init {
        try { before.delete(); trail.renameTo(before) } catch (e: Exception) { }
        report = try { look() } catch (e: Throwable) { "" }
        mark("start")
    }

    /** A few words about what is going on, so a report says what came just before. */
    fun mark(what: String) { try { synchronized(this) { if (trail.length() < 20_000) trail.appendText(SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(Date()) + " " + what + "\n") } } catch (e: Throwable) { } }

    fun caught(t: Thread, e: Throwable) { try { val w = StringWriter(); e.printStackTrace(PrintWriter(w)); crash.writeText("thread ${t.name}\n$w".take(9000)) } catch (x: Throwable) { } }

    private fun look(): String {
        val b = StringBuilder(); var engine = false
        if (crash.exists()) { b.append(crash.readText()).append('\n'); crash.delete() }
        if (Build.VERSION.SDK_INT >= 30) {
            val seen = prefs.getLong("seen", 0); val m = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val l = m.getHistoricalProcessExitReasons(null, 0, 8).filter { it.timestamp > seen && it.processName == context.packageName }
            m.getHistoricalProcessExitReasons(null, 0, 1).firstOrNull()?.let { prefs.edit().putLong("seen", it.timestamp).apply() }
            for (x in l) {
                val why = when (x.reason) { ApplicationExitInfo.REASON_CRASH -> "app error"; ApplicationExitInfo.REASON_CRASH_NATIVE -> "engine crash"; ApplicationExitInfo.REASON_ANR -> "did not answer"; ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "could not start"; ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "used too much"; else -> continue }
                if (x.reason == ApplicationExitInfo.REASON_CRASH_NATIVE) engine = true
                b.append("closed: $why, status ${x.status}, memory ${x.pss / 1024} MB, ${x.description ?: ""}\n")
                if (Build.VERSION.SDK_INT >= 31 && x.reason != ApplicationExitInfo.REASON_CRASH && b.length < 9000) try { x.traceInputStream?.use { b.append(words(it.readBytes().copyOf(400_000), x.reason == ApplicationExitInfo.REASON_CRASH_NATIVE)).append('\n') } } catch (e: Exception) { }
            }
        }
        if (engine) { val n = prefs.getInt("engine", 0) + 1; prefs.edit().putInt("engine", n).putBoolean("safe", true).apply() }
        if (b.isEmpty()) return ""
        val web = try { if (Build.VERSION.SDK_INT >= 26) WebView.getCurrentWebViewPackage()?.let { "${it.packageName} ${it.versionName}" } else null } catch (e: Throwable) { null }
        return "${context.getString(R.string.app_name)} ${context.app.version}, Android ${Build.VERSION.RELEASE} (${Build.VERSION.SDK_INT}), ${Build.MANUFACTURER} ${Build.MODEL}, ${Build.HARDWARE}\npages: $web, safe drawing: $safe\n\n$b\nbefore it:\n" + (try { before.readText().takeLast(2500) } catch (e: Exception) { "" })
    }

    /** The readable parts of Android's crash record: the message, and the names of the libraries and functions. */
    private fun words(d: ByteArray, native: Boolean): String {
        if (!native) return String(d, Charsets.UTF_8).trimEnd('\u0000').lineSequence().dropWhile { !it.startsWith("\"main\"") }.take(45).joinToString("\n")
        val o = StringBuilder(); val s = StringBuilder(); var last = ""
        for (c in d) {
            if (c in 32..126) { s.append(c.toInt().toChar()); continue }
            if (s.length >= 7) { val w = s.toString().take(260); if (w != last && (w.contains(".so") || w.contains(".apk") || w.contains("::") || w.contains("SIG") || w.contains("abort", true) || w.contains("check", true) || w.contains("fatal", true) || w.startsWith("_Z") || w.contains(' '))) { o.append(w).append('\n'); last = w } }
            s.setLength(0); if (o.length > 6000) break
        }
        return o.toString()
    }
    fun drawNormally() { prefs.edit().putBoolean("safe", false).putInt("engine", 0).apply() }
}
