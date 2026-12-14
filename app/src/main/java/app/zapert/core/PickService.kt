package app.zapert.core

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import app.zapert.MainActivity
import app.zapert.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

/** The strategy picker window: progress while it runs, then the result. */
sealed interface PickState {
    data class Running(val progress: Controller.PickProgress?) : PickState
    data class Finished(val result: Controller.PickResult) : PickState
}

/**
 * Runs the strategy picker in a foreground service for its few minutes: without it Android freezes or
 * kills a minimized app, and the picker would stop halfway with a test strategy left running.
 * The service lives only while the picker runs. State is shared with the screen through [state].
 */
class PickService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CANCEL) {
            requestCancel()
            if (running) showProgress(Controller.PickProgress.Stopping)
            return START_NOT_STICKY
        }
        if (running) return START_NOT_STICKY
        running = true
        cancel.set(false)
        _state.value = PickState.Running(null)
        ServiceCompat.startForeground(
            this, ID, notification(null),
            if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0,
        )
        scope.launch {
            val result = try {
                Controller.pickStrategy(
                    applicationContext,
                    progress = { p ->
                        // after Stop the screen keeps showing "Stopping", not the next strategy
                        if (!cancel.get()) {
                            _state.value = PickState.Running(p)
                            showProgress(p)
                        }
                    },
                    cancelled = { cancel.get() },
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                // never crash over a test: show it as a failure
                Controller.PickResult.Failed(Zapret.Outcome(false, Zapret.Failure.Unknown, e.toString()))
            }
            _state.value = PickState.Finished(result)
            running = false
            ZapretTileService.requestUpdate(applicationContext)
            ServiceCompat.stopForeground(this@PickService, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    // without the notification permission the progress is just not shown; the service still runs
    @android.annotation.SuppressLint("MissingPermission")
    private fun showProgress(p: Controller.PickProgress) {
        runCatching { NotificationManagerCompat.from(this).notify(ID, notification(p)) }
    }

    private fun notification(p: Controller.PickProgress?): android.app.Notification {
        val ctx = AppLocale.localized(this)
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, ctx.getString(R.string.pick_title), NotificationManager.IMPORTANCE_LOW)
                .apply { setShowBadge(false) }
        )
        val open = PendingIntent.getActivity(
            this, 2, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stop = PendingIntent.getService(
            this, 3, Intent(this, PickService::class.java).setAction(ACTION_CANCEL),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val b = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_tile)
            .setContentTitle(ctx.getString(R.string.pick_title))
            .setContentIntent(open)
            .addAction(0, ctx.getString(R.string.pick_cancel), stop)
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        when (p) {
            is Controller.PickProgress.Testing -> b
                .setContentText(ctx.getString(R.string.pick_testing, p.name, p.index, p.total))
                .setProgress(p.total, p.index, false)
            Controller.PickProgress.Stopping -> b.setContentText(ctx.getString(R.string.pick_stopping)).setProgress(0, 0, true)
            else -> b.setContentText(ctx.getString(R.string.pick_baseline)).setProgress(0, 0, true)
        }
        return b.build()
    }

    companion object {
        private const val ID = 2
        private const val CHANNEL = "pick"
        private const val ACTION_CANCEL = "app.zapert.action.PICK_CANCEL"

        private val _state = MutableStateFlow<PickState?>(null)
        /** Running or finished picker for the screen; null when there is nothing to show. */
        val state: StateFlow<PickState?> = _state.asStateFlow()
        private val cancel = AtomicBoolean(false)
        @Volatile private var running = false

        fun start(context: Context) {
            if (running) return
            ContextCompat.startForegroundService(context, Intent(context, PickService::class.java))
        }

        /** Stop from the app: through the service, so its notification says "Stopping" at once too. */
        fun stop(context: Context) {
            requestCancel()
            if (running) runCatching { context.startService(Intent(context, PickService::class.java).setAction(ACTION_CANCEL)) }
        }

        /** Stop: shown at once, the run itself ends after the current step (seconds). */
        private fun requestCancel() {
            cancel.set(true)
            if (running) _state.value = PickState.Running(Controller.PickProgress.Stopping)
        }

        /** The user closed the result. */
        fun clear() {
            if (!running) _state.value = null
        }
    }
}
