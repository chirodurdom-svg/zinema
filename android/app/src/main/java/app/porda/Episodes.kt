package app.porda

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** Looks whether a series on a watchlist has new episodes, tells it, and downloads them when that is chosen. */
object Episodes {
    /** Which episodes are new. The first look at a series only remembers what is there. */
    fun fresh(known: Set<String>?, now: List<String>): List<String> = if (known == null) emptyList() else now.filter { it !in known }

    fun plan(c: Context) {
        try {
            val s = c.getSystemService(Context.JOB_SCHEDULER_SERVICE) as JobScheduler
            if (!c.app.settings.on("alerts") && !c.app.settings.on("autoget")) { s.cancel(7); return }
            if (Build.VERSION.SDK_INT >= 24 && s.getPendingJob(7) != null) return
            s.schedule(JobInfo.Builder(7, ComponentName(c, EpisodeJob::class.java)).setPeriodic(3 * 3_600_000L).setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED).setPersisted(true).build())
        } catch (e: Exception) { }
    }

    @Volatile private var last = 0L
    @Synchronized fun check(app: App) {
        val tell = app.settings.on("alerts"); val get = app.settings.on("autoget"); if (!tell && !get) return
        if (System.currentTimeMillis() - last < 20 * 60_000) return
        val f = File(app.filesDir, "episodes.json"); val seen = try { JSONObject(f.readText()) } catch (e: Exception) { JSONObject() }
        val grown = app.profiles.all().filter { !it.kids }.flatMap { app.store.listOf(it.id) }.distinct().mapNotNull { app.library.state.byId[it] }.filter { it.show }.take(150); val keep = JSONObject()
        var broken = false
        for (t in grown) {
            val old = seen.optJSONArray(t.id)?.let { a -> List(a.length()) { a.optString(it) }.toSet() }
            val files = if (broken) null else try { app.library.detail(t.id, 0)?.files } catch (e: IOException) { broken = true; null } catch (e: Exception) { null }
            if (files == null) { seen.optJSONArray(t.id)?.let { keep.put(t.id, it) }; continue }
            val new = fresh(old, files.map { it.id }); keep.put(t.id, JSONArray(files.map { it.id }))
            if (new.isEmpty()) continue
            val got = get && new.size <= 30 && app.downloads.addAll(t.id, new).startsWith("+")
            if (tell || got) show(app, t, files.filter { it.id in new }, got)
        }
        if (!broken) last = System.currentTimeMillis()
        try { val x = File(f.path + ".tmp"); x.writeText(keep.toString()); if (!x.renameTo(f)) { f.delete(); x.renameTo(f) } } catch (e: IOException) { }
    }

    private fun show(c: Context, t: Title, l: List<Video>, got: Boolean) {
        val m = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val b = if (Build.VERSION.SDK_INT >= 26) { m.createNotificationChannel(NotificationChannel("episodes", "New episodes", NotificationManager.IMPORTANCE_DEFAULT)); Notification.Builder(c, "episodes") } else @Suppress("DEPRECATION") Notification.Builder(c)
        val open = PendingIntent.getActivity(c, t.id.hashCode(), Intent(c, MainActivity::class.java).putExtra("page", "/t/${t.id}").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val text = (if (l.size == 1) "New episode: ${l[0].label}" else "${l.size} new episodes, up to ${l.last().label}") + if (got) ". Downloading." else ""
        try { m.notify(t.id, 5, b.setSmallIcon(R.drawable.play).setContentTitle(t.title).setContentText(text).setStyle(Notification.BigTextStyle().bigText(text)).setAutoCancel(true).setContentIntent(open).build()) } catch (e: Exception) { }
    }
}

class EpisodeJob : JobService() {
    override fun onStartJob(p: JobParameters): Boolean { thread(name = "episodes", priority = Thread.MIN_PRIORITY) { try { app.ready.await(90, TimeUnit.SECONDS); Episodes.check(app) } catch (e: Throwable) { }; jobFinished(p, false) }; return true }
    override fun onStopJob(p: JobParameters) = false
}
