package app.zapert.core

import android.content.ComponentName
import android.content.Context
import android.graphics.drawable.Icon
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

    private fun toggle() {
        val tile = qsTile ?: return
        if (busy) return
        busy = true
        generation++
        tile.state = Tile.STATE_UNAVAILABLE
        tile.updateTile()
        scope.launch {
            val status = try {
                withContext(Dispatchers.IO) {
                    Controller.toggle(applicationContext)
                    Zapret.status()
                }
            } finally {
                busy = false
            }
            render(status)
        }
    }

    private fun render(status: Zapret.Status) {
        val tile = qsTile ?: return
        val running = status as? Zapret.Status.Running
        tile.state = when (status) {
            is Zapret.Status.Running -> Tile.STATE_ACTIVE
            Zapret.Status.Stopped -> Tile.STATE_INACTIVE
            is Zapret.Status.Unknown -> Tile.STATE_UNAVAILABLE
        }
        tile.icon = Icon.createWithResource(this, R.drawable.ic_tile)
        tile.label = getString(R.string.app_name)
        tile.subtitle = running?.let { r -> Strategies.load(this).firstOrNull { it.id == r.strategyId }?.name ?: r.strategyId }
            ?: getString(R.string.tile_off)
        tile.updateTile()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        fun requestUpdate(context: Context) {
            runCatching { requestListeningState(context, ComponentName(context, ZapretTileService::class.java)) }
        }
    }
}
