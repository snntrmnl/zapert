package app.zapert.core

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import app.zapert.MainActivity
import app.zapert.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * "zapert is on" in the shade, with a Stop button. A plain notification, not a foreground service:
 * nfqws2 lives on its own as a root process, the app does not need to stay alive for it. So the
 * notification survives closing the app; only a force stop (or a swipe, Android 14+) removes it.
 */
object StatusNotification {
    private const val CHANNEL = "status"
    private const val ID = 1
    const val ACTION_STOP = "app.zapert.action.STOP"

    /** Android 13+ needs the runtime permission; then the app switch and our channel must be on. */
    fun allowed(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(
                context, Manifest.permission.POST_NOTIFICATIONS,
            ) != PackageManager.PERMISSION_GRANTED
        ) return false
        return NotificationManagerCompat.from(context).areNotificationsEnabled() && !channelBlocked(context)
    }

    /** The user switched off just our channel in the system settings. */
    fun channelBlocked(context: Context): Boolean =
        context.getSystemService(NotificationManager::class.java).getNotificationChannel(CHANNEL)
            ?.importance == NotificationManager.IMPORTANCE_NONE

    const val CHANNEL_ID = CHANNEL

    /** Shows or removes the notification to match [status]. Unknown leaves it as it is. */
    fun sync(context: Context, status: Zapret.Status) {
        val app = context.applicationContext
        when (status) {
            is Zapret.Status.Running ->
                if (Prefs(app).notification && allowed(app)) show(app, status) else cancel(app)
            Zapret.Status.Stopped -> cancel(app)
            is Zapret.Status.Unknown -> if (!Prefs(app).notification) cancel(app)
        }
    }

    fun cancel(context: Context) = NotificationManagerCompat.from(context).cancel(ID)

    // only called after allowed(); a revoke in between is caught by runCatching
    @SuppressLint("MissingPermission")
    private fun show(context: Context, running: Zapret.Status.Running) {
        val ctx = AppLocale.localized(context)
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, ctx.getString(R.string.notif_channel), NotificationManager.IMPORTANCE_LOW).apply {
                setShowBadge(false)
            }
        )
        val strategy = Strategies.load(context).firstOrNull { it.id == running.strategyId }?.name ?: running.strategyId
        val text = if (running.youtubeWs) ctx.getString(R.string.notif_text_ws, strategy) else strategy
        val open = PendingIntent.getActivity(
            context, 0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stop = PendingIntent.getBroadcast(
            context, 1,
            Intent(context, StatusActionReceiver::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_tile)
            .setContentTitle(ctx.getString(R.string.notif_title))
            .setContentText(text)
            .setContentIntent(open)
            .addAction(
                // Android 12+: on the lock screen the button asks to unlock first, like the tile
                NotificationCompat.Action.Builder(0, ctx.getString(R.string.notif_stop), stop)
                    .setAuthenticationRequired(true)
                    .build()
            )
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(running.since != null)
            .setWhen(running.since ?: System.currentTimeMillis())
            .setUsesChronometer(running.since != null)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(ID, n) }
    }
}

/** The Stop button of [StatusNotification]. Same path as the tile, so prefs and tile stay in step. */
class StatusActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != StatusNotification.ACTION_STOP) return
        val pending = goAsync()
        val app = context.applicationContext
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                // a broadcast may not run long: wait a few seconds at most. The stop itself runs in
                // Controller's own scope and finishes anyway; the notification follows its result.
                withTimeoutOrNull(8_000) { Controller.stop(app) }
            } finally {
                ZapretTileService.requestUpdate(app)
                pending.finish()
            }
        }
    }
}
