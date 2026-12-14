package app.zapert.core

import android.content.ComponentName
import android.content.Context
import android.graphics.drawable.Icon
import android.os.SystemClock
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import app.zapert.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Quick Settings tile: tap to turn zapert on/off with the selected strategy.
 * ACTIVE_TILE: the system binds it when the app asks (requestUpdate) and when the shade opens.
 * On a locked secure device the tap asks to unlock first: it is a root switch for network traffic.
 */
class ZapretTileService : TileService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var listening: Job? = null
    private var busy = false
    /** Results of older status reads are dropped (a tap may have changed the state since). */
    private var generation = 0

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(AppLocale.wrap(base, Prefs(base).language))
    }

    override fun onStartListening() {
        super.onStartListening()
        refresh()
        listening?.cancel()
        listening = scope.launch { Controller.version.drop(1).collect { refresh() } }
    }

    override fun onStopListening() {
        listening?.cancel()
        super.onStopListening()
    }

    private fun refresh() {
        if (busy) return
        val gen = ++generation
        scope.launch {
            val status = withContext(Dispatchers.IO) { Zapret.status() }
            if (gen == generation && !busy) render(status)
        }
    }

    override fun onClick() {
        super.onClick()
        if (isSecure && isLocked) unlockAndRun { toggle() } else toggle()
    }

    /**
     * The switch runs in an app-wide scope: the shade may close and the system may destroy this service
     * before it ends. No intermediate tile update (an active tile gets few of them per listening cycle);
     * when done, a new listening cycle is requested and shows the real result.
     */
    private fun toggle() {
        if (busy || inFlight != null) return
        val turningOn = qsTile?.state != Tile.STATE_ACTIVE
        busy = true
        inFlight = turningOn
        note = null
        generation++
        qsTile?.let { renderPending(it, turningOn) }  // at once: the tap was taken, it is working
        val app = applicationContext
        appScope.launch {
            var result: Zapret.Outcome? = null
            try {
                result = Controller.toggle(app)
            } finally {
                inFlight = null
                note = when {
                    result == null -> R.string.tile_no_root
                    !result.ok -> R.string.tile_failed
                    else -> null
                }?.let { it to SystemClock.elapsedRealtime() + NOTE_MS }
                withContext(Dispatchers.Main) {
                    busy = false
                    refresh()  // shade still open: show the result now
                }
                requestUpdate(app)  // shade closed or service gone: the next listening cycle shows it
            }
        }
    }

    private fun renderPending(tile: Tile, turningOn: Boolean) {
        // dimmed and not clickable while root works; the final render brings it back
        tile.state = Tile.STATE_UNAVAILABLE
        tile.icon = Icon.createWithResource(this, R.drawable.ic_tile)
        tile.label = getString(R.string.app_name)
        tile.subtitle = getString(if (turningOn) R.string.tile_starting else R.string.tile_stopping)
        tile.updateTile()
    }

    private fun render(status: Zapret.Status) {
        val tile = qsTile ?: return
        inFlight?.let { return renderPending(tile, it) }  // a switch started by an earlier instance
        val running = status as? Zapret.Status.Running
        tile.state = when (status) {
            is Zapret.Status.Running -> Tile.STATE_ACTIVE
            Zapret.Status.Stopped -> Tile.STATE_INACTIVE
            // a single failed read must not leave an unclickable tile
            is Zapret.Status.Unknown -> Tile.STATE_INACTIVE
        }
        tile.icon = Icon.createWithResource(this, R.drawable.ic_tile)
        tile.label = getString(R.string.app_name)
        val failed = note?.takeIf { SystemClock.elapsedRealtime() < it.second }?.first
        tile.subtitle = failed?.let { getString(it) }
            ?: running?.let { r -> Strategies.load(this).firstOrNull { it.id == r.strategyId }?.name ?: r.strategyId }
            ?: getString(R.string.tile_off)
        tile.updateTile()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        /** A switch is in flight (true = turning on), also across service instances. */
        @Volatile private var inFlight: Boolean? = null
        /** Why the last switch failed, shown on the tile until the time (elapsedRealtime) passes. */
        @Volatile private var note: Pair<Int, Long>? = null
        private const val NOTE_MS = 15_000L

        fun requestUpdate(context: Context) {
            runCatching { requestListeningState(context, ComponentName(context, ZapretTileService::class.java)) }
        }
    }
}
