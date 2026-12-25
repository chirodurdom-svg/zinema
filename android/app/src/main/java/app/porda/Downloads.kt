package app.porda

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Build
import android.net.Uri
import android.os.IBinder
import android.os.PowerManager
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.Calendar
import kotlin.concurrent.thread

class Download(val id: String, val title: String, val name: String, val label: String, val url: String, val file: String, @Volatile var size: Long, @Volatile var state: String) {
    /** The folder it came from, such as "Season 1": those belong together in the list. */
    var part = ""
    @Volatile var got = 0L
    @Volatile var checked = 0L
    @Volatile var speed = 0L
    /** When it was watched to the end, while "Delete after watching" is on. */
    @Volatile var watched = 0L
    @Volatile var error = ""
    /** Asked for by hand although downloads wait for the night. */
    @Volatile var now = false
}

/** The list of downloads. [DownloadService] does the fetching, as many files at a time as chosen in Settings. */
class Downloads(private val context: Context) {
    private val store = File(context.filesDir, "downloads.json")
    private val all = ArrayList<Download>()
    private val prefs = context.getSharedPreferences("downloads", Context.MODE_PRIVATE)
    var wifiOnly: Boolean
        get() = prefs.getBoolean("wifi", true)
        set(v) { prefs.edit().putBoolean("wifi", v).apply() }
    /** Wi-Fi or a cable; mobile data only when it is allowed. */
    fun mayLoad(): Boolean {
        if (!wifiOnly) return true
        return try {
            val m = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager; val c = m.getNetworkCapabilities(m.activeNetwork) ?: return false
            c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || c.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        } catch (e: Exception) { true }
    }
    val places = Places(context, context.app.settings)
    /** False once the list could not be read, and from then on: files no download knows may then be films of somebody. */
    private var known: Boolean
        get() = prefs.getBoolean("known", true)
        set(v) { prefs.edit().putBoolean("known", v).apply() }
    private val notes = File(context.filesDir, "parts").also { it.mkdirs() }
    fun note(d: Download) = File(notes, d.id)

    init {
        try {
            val a = JSONArray(store.readText())
            for (i in 0 until a.length()) a.getJSONObject(i).let { o ->
                val d = Download(o.getString("id"), o.getString("title"), o.getString("name"), o.getString("label"), o.getString("url"), o.getString("file").let { if (it.startsWith("/") || it.startsWith("content:")) it else File(places.phone, it).path }, o.getLong("size"), o.getString("state"))
                d.part = o.optString("part").ifEmpty { if (d.label.contains(", ")) d.label.substringBefore(", ") else "" }
                d.watched = o.optLong("watched", 0)
                d.got = if (d.state == "done") d.size else o.optLong("got", -1).let { if (it >= 0) it else maxOf(0, places.length(d.file)) }
                if (d.state == "running") d.state = "queued"   // the phone was switched off in between: goes on when the app opens
                all.add(d)
            }
        } catch (e: Exception) { if (store.exists()) known = false }
        kotlin.concurrent.thread(name = "tidy", priority = Thread.MIN_PRIORITY) { try { tidy(); expire() } catch (e: Throwable) { } }
    }

    // Files that could not be deleted at once, for example because the card was out: tried again at each start.
    private var bin: Set<String>
        get() = prefs.getStringSet("bin", null)?.toSet() ?: emptySet()
        set(v) { prefs.edit().putStringSet("bin", v).apply() }
    private fun remove(where: String) { val gone = places.delete(where); synchronized(this) { bin = if (gone) bin - where else bin + where } }
    /** Leaves nothing behind: unfinished deletions, and files in the app's own folders that no download knows. */
    fun tidy() {
        for (w in bin) remove(w)
        if (!known) return   // the list could not be read: every film would look forgotten
        val mine = synchronized(this) { all.map { it.file }.toSet() }; val ids = synchronized(this) { all.map { it.id }.toSet() }
        for (d in places.own()) d.listFiles()?.forEach { if (it.isFile && it.path !in mine && System.currentTimeMillis() - it.lastModified() > 600_000) it.delete() }
        notes.listFiles()?.forEach { if (it.name.removeSuffix(".tmp") !in ids) it.delete() }
    }
    /** Is the finished file still there? Looked at again every few seconds only. */
    private fun there(d: Download): Boolean { val n = System.currentTimeMillis(); if (n - d.checked < 15_000) return true; if (places.length(d.file) < 0) return false; d.checked = n; return true }

    @Synchronized fun save() {
        val a = JSONArray(); for (d in all) a.put(JSONObject().put("id", d.id).put("title", d.title).put("name", d.name).put("label", d.label).put("part", d.part).put("url", d.url).put("file", d.file).put("size", d.size).put("got", d.got).put("state", d.state).put("watched", d.watched))
        try { val t = File(store.path + ".tmp"); t.writeText(a.toString()); if (!t.renameTo(store)) { store.delete(); t.renameTo(store) } } catch (e: IOException) { }
    }
    @Synchronized fun find(id: String): Download? = all.firstOrNull { it.id == id }
    @Synchronized fun next(): Download? = all.firstOrNull { it.state == "running" } ?: all.firstOrNull { it.state == "queued" && (it.now || due()) }
    /** What a worker of the service has in hand; no other one takes it. */
    private val taken = HashSet<String>()
    private fun ready() = all.filter { it.id !in taken && (it.state == "running" || (it.state == "queued" && (it.now || due()))) }
    @Synchronized fun take(): Download? = ready().let { l -> l.firstOrNull { it.state == "running" } ?: l.firstOrNull() }?.also { taken.add(it.id) }
    @Synchronized fun letGo(d: Download) { taken.remove(d.id) }
    @Synchronized fun toDo(): Int = ready().size
    @Synchronized fun running(): List<Download> = all.filter { it.state == "running" }
    fun most(): Int = context.app.settings.int("parallel").coerceIn(1, 5)
    /** From one to seven at night, when that is chosen in Settings. */
    fun due(at: Calendar = Calendar.getInstance()): Boolean = !context.app.settings.on("night") || at.get(Calendar.HOUR_OF_DAY) in 1..6
    fun untilNight(at: Calendar = Calendar.getInstance()): Long = (at.clone() as Calendar).let { c -> c.set(Calendar.HOUR_OF_DAY, 1); c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 5); if (!c.after(at)) c.add(Calendar.DAY_OF_MONTH, 1); c.timeInMillis - at.timeInMillis }
    @Synchronized fun held(): Boolean = all.any { it.state == "queued" && !it.now } && !due()
    private val bell = Object()
    /** Something changed: the service looks again. */
    fun ring() { synchronized(bell) { bell.notifyAll() } }
    fun rest(ms: Long) { synchronized(bell) { bell.wait(ms) } }
    /** Goes on with what was waiting when the app was closed. */
    fun wake() { if (synchronized(this) { all.any { it.state == "queued" } }) start() }
    @Synchronized fun waiting(): Int = all.count { it.state == "queued" }
    @Synchronized fun ofTitle(title: String): List<Download> = all.filter { it.title == title && it.state == "done" && there(it) }.sortedWith { a, b -> Parse.natural(a.label, b.label) }
    /** The saved copy of a video, when there is one. */
    fun local(id: String): Uri? = find(id)?.takeIf { it.state == "done" && there(it) }?.let { places.uri(it.file) }

    /** @param may which titles this profile may see */
    @Synchronized fun list(may: (String) -> Boolean = { true }): String {
        val b = StringBuilder()
        b.append(Json.arr(all.asReversed().filter { may(it.title) }) { x, d ->
            if (d.state == "done" && !there(d)) { d.state = "failed"; d.error = "The file was removed from the phone." }
            Json.obj(x, "id", d.id, "title", d.title, "name", d.name, "label", d.label, "part", d.part, "size", d.size, "got", if (d.state == "done") d.size else d.got, "speed", d.speed, "state", d.state, "held", (d.state == "queued" && !d.now && !due()).takeIf { it }, "error", d.error)
        }.s)
        return b.toString()
    }

    fun add(title: String, id: String): String {
        find(id)?.let { d -> if (d.state == "done" && there(d)) return "Already downloaded"; if (d.state == "running" || d.state == "queued") return "Already in Downloads"; resume(id); return "" }
        return addAll(title, listOf(id)).let { if (it.startsWith("+")) "" else it }
    }
    /** Puts several files of one title in the line. @return "+" and how many, or what went wrong */
    fun addAll(title: String, ids: List<String>): String {
        val t = context.app.library.state.byId[title] ?: return "This title is no longer on the server."
        val files = (try { context.app.library.detail(title)?.files } catch (e: IOException) { null }) ?: return "The media server did not answer."
        if (t.host.startsWith("@") && Servers.find(t.host.substring(1))?.save == false) return "This server does not allow downloads."
        val want = files.filter { it.id in ids && find(it.id).let { d -> d == null || (d.state == "done" && !there(d)) } }
        if (want.isEmpty()) return "Already in Downloads"
        val need = want.sumOf { it.size } + synchronized(this) { all.filter { it.state == "queued" || it.state == "running" }.sumOf { maxOf(0, it.size - it.got) } }
        val free = places.free(); if (free >= 0 && free < need + 200_000_000) return "Not enough space: ${need / 100_000_000 / 10.0} GB needed, ${free / 100_000_000 / 10.0} GB free. Choose fewer, or another place in Settings."
        var n = 0
        for (f in want) {
            find(f.id)?.let { delete(it.id) }
            val where = try { places.create(f.id, f.name) } catch (e: Exception) { if (n == 0) return "The download folder cannot be used. Choose another one in Settings."; break }
            val name = if (t.show || t.n > 1) Parse.full(f.group, f.label) else if (t.year > 0) t.year.toString() else ""
            synchronized(this) { all.add(Download(f.id, title, t.title, name, Servers.keep(t.host, f.href), where, f.size, "queued").also { it.part = if (t.show) f.group.ifEmpty { "Episodes" } else "" }) }; n++
        }
        save(); start(); return "+$n"
    }
    /** Smart download: the episode after one that is on the phone and being watched joins the line.
     *  @return its name when it was added just now, empty when there is nothing to do, null when the server did not answer */
    fun smart(title: String, id: String): String? {
        if (!context.app.settings.on("smart") || find(id)?.state != "done") return ""
        val t = context.app.library.state.byId[title] ?: return null; if (!t.show) return ""
        val files = (try { context.app.library.detail(title)?.files } catch (e: IOException) { null }) ?: return null
        val n = files.getOrNull(files.indexOfFirst { it.id == id }.also { if (it < 0) return "" } + 1) ?: return ""
        if (find(n.id) != null) return ""   // there already, in the line, or paused on purpose
        return if (addAll(title, listOf(n.id)).startsWith("+")) n.label else ""
    }
    /** The download was still writing when it was deleted: now that it has let go, the file goes too. */
    fun gone(d: Download) = remove(d.file)
    fun pause(id: String) { find(id)?.let { if (it.state != "done") { it.state = "paused"; it.speed = 0; save(); ring() } } }
    fun resume(id: String) { find(id)?.let { if (it.state != "done") { it.error = ""; it.now = true; it.state = "queued"; save(); start() } } }
    fun delete(id: String) { val d = find(id) ?: return; d.state = "deleted"; synchronized(this) { all.remove(d) }; save(); note(d).delete(); remove(d.file) }

    // ---- delete after watching: at once, or some hours later
    /** The video in the player; it is never deleted while it is open. */
    @Volatile var playing = ""
    fun watched(id: String) { if (context.app.settings.on("autodelete")) find(id)?.takeIf { it.state == "done" }?.let { it.watched = System.currentTimeMillis(); save() } }
    /** Opened again before its time was up: the hours are counted from now. */
    fun opened(id: String) { playing = id; find(id)?.takeIf { it.watched > 0 }?.let { it.watched = System.currentTimeMillis(); save() } }
    /** Deletes what is due and asks Android to come back for the next one. */
    @Synchronized fun expire(now: Long = System.currentTimeMillis()) {
        val set = context.app.settings
        if (!set.on("autodelete")) { if (all.any { it.watched > 0 }) { all.forEach { it.watched = 0 }; save() }; Expire.plan(context, -1); return }   // switched off: nothing may go later by surprise
        val wait = maxOf(0, set.int("deleteafter")) * 3_600_000L
        all.filter { it.watched > 0 && it.state == "done" && it.id != playing && now >= it.watched + wait }.forEach { delete(it.id) }
        Expire.plan(context, all.filter { it.watched > 0 && it.id != playing }.minOfOrNull { it.watched + wait - now } ?: -1)
    }

    private fun start() { ring(); val i = Intent(context, DownloadService::class.java); try { if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(i) else context.startService(i) } catch (e: Exception) { } }
}

class DownloadService : Service() {
    private val workers = HashSet<Thread>()
    @Volatile private var stopped = false
    @Volatile private var lastStart = 0
    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        lastStart = id
        val n = note(app.downloads.next())
        try { if (Build.VERSION.SDK_INT >= 29) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) else startForeground(1, n) } catch (e: Exception) { stopSelf(); return START_NOT_STICKY }
        crew(true)
        return START_NOT_STICKY
    }

    /** One worker for each file, up to the number in Settings. */
    private fun crew(always: Boolean = false) = synchronized(this) {
        val list = app.downloads; var more = minOf(list.toDo(), list.most() - workers.size); if (always && workers.isEmpty()) more = maxOf(1, more)
        repeat(maxOf(0, more)) { val t = thread(start = false, name = "download") { work() }; workers.add(t); t.start() }
    }

    private fun note(d: Download?): Notification {
        val all = app.downloads.running(); val many = d != null && all.size > 1
        val m = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val b = if (Build.VERSION.SDK_INT >= 26) { m.createNotificationChannel(NotificationChannel("downloads", "Downloads", NotificationManager.IMPORTANCE_LOW)); Notification.Builder(this, "downloads") } else @Suppress("DEPRECATION") Notification.Builder(this)
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java).putExtra("page", "downloads"), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val size = if (many) all.sumOf { it.size } else d?.size ?: 0; val got = if (many) all.sumOf { it.got } else d?.got ?: 0; val speed = if (many) all.sumOf { it.speed.toDouble() } else (d?.speed ?: 0).toDouble(); val p = if (size > 0) (got * 100 / size).toInt() else 0
        return b.setSmallIcon(android.R.drawable.stat_sys_download).setContentTitle(if (many) "${all.size} downloads" else d?.let { listOf(it.name, it.label).filter { x -> x.isNotEmpty() }.joinToString(", ") } ?: "Downloads")
            .setContentText(if (d == null) (if (app.downloads.held()) "Waits until 1:00 at night" else "") else "$p%" + (if (speed > 0) ", %.1f MB/s".format(speed / 1e6) else "")).setProgress(if (d == null) 0 else 100, p, d != null && size == 0L).setOngoing(true).setOnlyAlertOnce(true).setContentIntent(open).build()
    }

    private fun work() {
        val list = app.downloads
        val wake = (getSystemService(Context.POWER_SERVICE) as PowerManager).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "porda:download").apply { setReferenceCounted(false) }
        @Suppress("DEPRECATION") val wifi = (applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager)?.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "porda:download")?.apply { setReferenceCounted(false) }
        try {
            while (!stopped) {
                if (synchronized(this) { workers.size > list.most() }) break   // fewer at a time were chosen meanwhile
                val d = list.take()
                if (d == null) {
                    if (!list.held() || synchronized(this) { workers.size > 1 }) break
                    // Waits for the night without keeping the phone awake; an alarm wakes it at one o'clock.
                    if (wake.isHeld) wake.release(); try { if (wifi?.isHeld == true) wifi.release() } catch (e: Exception) { }
                    val ms = list.untilNight(); NightAlarm.set(this, ms); (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).notify(1, note(null)); list.rest(ms + 1000); continue
                }
                try {
                crew(); wake.acquire(6 * 3_600_000L); try { wifi?.acquire() } catch (e: Exception) { }
                d.state = "running"; d.error = ""; list.save()
                var fails = 0; var seen = d.got
                while (d.state == "running" && !stopped) try {
                    var waited = 0
                    while (d.state == "running" && !stopped && !list.mayLoad()) {
                        d.speed = 0; d.error = "Waiting for Wi-Fi"
                        if (++waited > 300) { d.error = "No Wi-Fi. Tap Resume when it is back."; d.state = "paused" } else list.rest(2000)
                    }
                    if (d.state != "running" || stopped) break
                    d.error = ""; fetch(d); break
                } catch (e: Full) { d.error = e.message!!; d.state = "failed" } catch (e: IOException) {
                    val now = d.got; if (now > seen + 1_000_000) { fails = 0; seen = now }   // it did move on: keep trying
                    if (d.state != "running") break
                    if (++fails > 8) { d.error = "The media server did not answer. Tap Resume on your home Wi-Fi."; d.state = "failed" } else { d.speed = 0; list.rest(minOf(30_000L, 1500L * fails * fails)) }
                }
                d.speed = 0; if (stopped && d.state == "running") d.state = "paused"
                } finally { list.letGo(d) }
                list.save()
            }
        } catch (e: InterruptedException) { } finally {
            if (wake.isHeld) wake.release(); try { if (wifi?.isHeld == true) wifi.release() } catch (e: Exception) { }
            val last = synchronized(this) { workers.remove(Thread.currentThread()); workers.isEmpty() }
            if (!last) { if (!stopped) crew() }
            else if (!stopped && (list.toDo() > 0 || list.held())) crew(true)   // something was added in the last moment
            else { @Suppress("DEPRECATION") stopForeground(true); stopSelfResult(lastStart) }
        }
    }

    private class Full(m: String) : Exception(m)

    private fun fetch(d: Download) {
        val list = app.downloads; val places = list.places; val note = list.note(d)
        if (d.size <= 0) {   // the list did not know the size: ask
            val c = Net.open(Servers.resolve(d.url), 20000); try { c.requestMethod = "HEAD"; if (c.responseCode != 200 || c.contentLengthLong <= 0) throw IOException("answer ${c.responseCode}"); d.size = c.contentLengthLong } finally { c.disconnect() }
        }
        var real = places.length(d.file)
        if (real < 0 && d.file.startsWith("content:")) throw Full("The download folder cannot be reached. Cancel it and choose another place in Settings.")
        if (real < 0) { real = 0; note.delete() }
        val parts = Parts(Servers.resolve(d.url), d.size, note); val n = maxOf(2, 8 / list.running().size.coerceAtLeast(1)).let { if (places.manyAtOnce(d.file)) it else 1 }
        parts.open(if (note.exists()) 0 else real, n, real); d.got = parts.got
        if (!parts.finished) {
            val free = places.freeAt(d.file).let { if (it < 0) Long.MAX_VALUE else it }
            if (free < d.size - maxOf(d.got, 0) + 50_000_000) throw Full("Not enough space. Delete something, or choose another place in Settings.")
            val out = try { places.open(d.file) } catch (e: IOException) { throw Full("The download folder cannot be reached.") }
            try {
                var mark = System.currentTimeMillis(); var before = parts.got; var shown = 0L; var allowed = true; var looked = 0L
                parts.load(out.channel, n, { d.state == "running" && !stopped && allowed }) {
                    val t = System.currentTimeMillis(); d.got = parts.got
                    if (t - mark >= 1000) { d.speed = (d.got - before) * 1000 / (t - mark); before = d.got; mark = t }
                    if (t - looked > 2000) { looked = t; allowed = list.mayLoad() }
                    if (t - shown > 2000) { shown = t; (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).notify(1, note(d)); list.save() }
                }
                if (!allowed) throw IOException("left the Wi-Fi")
            } catch (e: Parts.NoRoom) { throw Full(if (places.freeAt(d.file) in 0..60_000_000) "Not enough space left." else "This place does not take the file. Memory cards often stop at 4 GB; choose another place in Settings.")
            } catch (e: Parts.Changed) { note.delete(); d.size = e.size; d.got = 0; throw e
            } finally { out.close() }
        }
        d.got = parts.got
        if (d.state == "deleted") { note.delete(); list.gone(d); return }
        if (d.state != "running" || stopped) return
        if (!parts.finished) throw IOException("broke off")
        d.checked = 0; d.state = "done"; note.delete()
    }

    override fun onDestroy() { stopped = true; app.downloads.ring(); super.onDestroy() }
}

/** Wakes the phone for the downloads that wait for the night. */
class NightAlarm : android.content.BroadcastReceiver() {
    companion object {
        fun set(c: Context, ms: Long) { try { (c.getSystemService(Context.ALARM_SERVICE) as android.app.AlarmManager).setAndAllowWhileIdle(android.app.AlarmManager.RTC_WAKEUP, System.currentTimeMillis() + ms, PendingIntent.getBroadcast(c, 9, Intent(c, NightAlarm::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)) } catch (e: Exception) { } }
    }
    override fun onReceive(c: Context, i: Intent) { try { (c.getSystemService(Context.POWER_SERVICE) as PowerManager).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "porda:night").acquire(20_000) } catch (e: Exception) { }; c.app.downloads.wake() }
}

/** Wakes the app when a watched download is due, also after the phone was restarted. */
class Expire : android.app.job.JobService() {
    companion object {
        fun plan(c: Context, ms: Long) {
            try {
                val s = c.getSystemService(Context.JOB_SCHEDULER_SERVICE) as android.app.job.JobScheduler
                if (ms < 0) s.cancel(8) else s.schedule(android.app.job.JobInfo.Builder(8, android.content.ComponentName(c, Expire::class.java)).setMinimumLatency(ms + 1000).setPersisted(true).build())
            } catch (e: Exception) { }
        }
    }
    override fun onStartJob(p: android.app.job.JobParameters): Boolean { thread(name = "expire") { try { app.downloads.expire() } catch (e: Throwable) { }; jobFinished(p, false) }; return true }
    override fun onStopJob(p: android.app.job.JobParameters) = true
}
