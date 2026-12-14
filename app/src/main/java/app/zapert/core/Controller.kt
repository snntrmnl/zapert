package app.zapert.core

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The only place that changes zapert's state. Activity, tile and boot job all go through it, so
 * "read the state -> decide -> act -> remember what the user wants" is one step and cannot interleave.
 *
 * Operations run in an app-wide scope: closing the activity or the shade does not cancel a half-done
 * root command, and [Prefs.wantRunning] is saved together with the result.
 */
object Controller {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()

    /** Bumped after every operation; screens and the tile refresh when it changes. */
    private val _version = MutableStateFlow(0L)
    val version: StateFlow<Long> = _version.asStateFlow()

    private suspend fun <T> op(block: suspend () -> T): T =
        scope.async { mutex.withLock { try { block() } finally { _version.value++ } } }.await()

    /** Copies new files after an app update. If zapert runs, it is stopped and restarted around it. */
    private suspend fun ensureDeployedLocked(context: Context): Boolean {
        if (Zapret.isDeployed(context)) return true
        val was = Zapret.status() as? Zapret.Status.Running
        if (was != null && !Zapret.stop().ok) return false
        val ok = Zapret.deploy(context)
        if (was != null) Zapret.start(was.strategyId, was.youtubeWs)
        return ok
    }

    suspend fun ensureDeployed(context: Context): Boolean = op { ensureDeployedLocked(context.applicationContext) }

    /** Starts (or restarts) with the strategy and mode saved in [Prefs]. */
    suspend fun start(context: Context): Zapret.Outcome = op {
        val app = context.applicationContext
        val prefs = Prefs(app)
        if (!ensureDeployedLocked(app)) return@op Zapret.Outcome(false, Zapret.Failure.Deploy)
        val r = Zapret.start(prefs.strategyId, prefs.youtubeWs)
        prefs.wantRunning = r.ok
        r
    }

    suspend fun stop(context: Context): Zapret.Outcome = op {
        val prefs = Prefs(context.applicationContext)
        prefs.wantRunning = false
        Zapret.stop()
    }

    /** Tile: flips the real state. Does nothing if the state cannot be read. */
    suspend fun toggle(context: Context): Zapret.Outcome? = op {
        val app = context.applicationContext
        val prefs = Prefs(app)
        when (Zapret.status()) {
            is Zapret.Status.Running -> { prefs.wantRunning = false; Zapret.stop() }
            Zapret.Status.Stopped -> {
                if (!ensureDeployedLocked(app)) return@op Zapret.Outcome(false, Zapret.Failure.Deploy)
                Zapret.start(prefs.strategyId, prefs.youtubeWs).also { prefs.wantRunning = it.ok }
            }
            is Zapret.Status.Unknown -> null
        }
    }

    /**
     * Restarts with the current prefs only if zapert is running right now (strategy, mode or list
     * changed). Returns null when it was not running, so nothing had to be applied.
     */
    suspend fun applyIfRunning(context: Context): Zapret.Outcome? = op {
        if (Zapret.status() !is Zapret.Status.Running) return@op null
        val prefs = Prefs(context.applicationContext)
        Zapret.start(prefs.strategyId, prefs.youtubeWs).also { prefs.wantRunning = it.ok }
    }

    /** Saves the user list, then applies it if zapert runs. */
    suspend fun saveDomains(context: Context, entries: List<String>): Pair<Boolean, Zapret.Outcome?> = op {
        if (!Zapret.writeUserDomains(entries)) return@op false to null
        if (Zapret.status() !is Zapret.Status.Running) return@op true to null
        val prefs = Prefs(context.applicationContext)
        true to Zapret.start(prefs.strategyId, prefs.youtubeWs).also { prefs.wantRunning = it.ok }
    }

    /** After boot: start only if the user still wants it and it is not running yet. */
    suspend fun autostart(context: Context): Zapret.Outcome? = op {
        val app = context.applicationContext
        val prefs = Prefs(app)
        if (!prefs.autostart || !prefs.wantRunning) return@op null
        if (!Root.available()) return@op null
        if (Zapret.status() !is Zapret.Status.Stopped) return@op null
        if (!ensureDeployedLocked(app)) return@op Zapret.Outcome(false, Zapret.Failure.Deploy)
        Zapret.start(prefs.strategyId, prefs.youtubeWs).also { prefs.wantRunning = it.ok }
    }

    suspend fun disableModule(): Boolean = op { Zapret.disableModule() }
}
