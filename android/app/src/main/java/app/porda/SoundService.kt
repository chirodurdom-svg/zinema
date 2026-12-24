package app.porda

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.os.Build
import android.os.IBinder

/** Keeps the sound going while the app is away, with play and stop in the notification. The player itself stays in [PlayerActivity]. */
class SoundService : Service() {
    companion object {
        /** @return false when Android does not allow it now */
        fun show(c: Context): Boolean = try { val i = Intent(c, SoundService::class.java); if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i) else c.startService(i); true } catch (e: Exception) { false }
        fun hide(c: Context) { try { c.stopService(Intent(c, SoundService::class.java)) } catch (e: Exception) { } }
    }
    override fun onBind(i: Intent?): IBinder? = null
    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        val p = PlayerActivity.Remote.player
        try { if (Build.VERSION.SDK_INT >= 29) startForeground(2, note(p), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK) else startForeground(2, note(p)) } catch (e: Exception) { stopSelf(); return START_NOT_STICKY }
        val what = i?.action
        if (p == null) stopSelf() else if (what != null) p.remote(what)
        return START_NOT_STICKY
    }
    override fun onTaskRemoved(i: Intent?) { PlayerActivity.Remote.player?.remote("stop"); stopSelf() }
    private fun act(what: String, icon: Int, name: String) = Notification.Action.Builder(Icon.createWithResource(this, icon), name, PendingIntent.getService(this, what.hashCode(), Intent(this, SoundService::class.java).setAction(what), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)).build()
    private fun note(p: PlayerActivity?): Notification {
        val m = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val b = if (Build.VERSION.SDK_INT >= 26) { m.createNotificationChannel(NotificationChannel("sound", "Background play", NotificationManager.IMPORTANCE_LOW)); Notification.Builder(this, "sound") } else @Suppress("DEPRECATION") Notification.Builder(this)
        val on = p?.sounding == true
        val open = PendingIntent.getActivity(this, 3, Intent(this, PlayerActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return b.setSmallIcon(R.drawable.play).setContentTitle(p?.soundTitle ?: getString(R.string.app_name)).setContentText(if (on) "Playing in the background" else "Paused").setOngoing(on).setContentIntent(open)
            .addAction(act("toggle", if (on) R.drawable.pause else R.drawable.play, if (on) "Pause" else "Play")).addAction(act("stop", R.drawable.lock, "Stop")).setStyle(Notification.MediaStyle().setShowActionsInCompactView(0, 1)).build()
    }
}
