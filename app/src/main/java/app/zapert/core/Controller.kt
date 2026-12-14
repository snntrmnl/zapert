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

    private suspend fun <T> op(context: Context?, block: suspend () -> T): T =
        scope.async {
            mutex.withLock {
                try {
                    block()
                } finally {
                    // the shade notification follows the real state after every change
                    if (context != null) runCatching { StatusNotification.sync(context, Zapret.status()) }
                    _version.value++
                }
            }
        }.await()

    /** Notification setting changed: show or remove it for the current state. */
    suspend fun syncNotification(context: Context) = op(context.applicationContext) {}

    /** Copies new files after an app update. If zapert runs, it is stopped and restarted around it. */
    private suspend fun ensureDeployedLocked(context: Context): Boolean {
        if (Zapret.isDeployed(context)) return true
        val was = Zapret.status() as? Zapret.Status.Running
        if (was != null && !Zapret.stop().ok) return false
        val ok = Zapret.deploy(context)
        if (was != null) Zapret.start(Strategies.orBase(context, was.strategyId), was.youtubeWs)
        return ok
    }

    suspend fun ensureDeployed(context: Context): Boolean = op(null) { ensureDeployedLocked(context.applicationContext) }

    /** Starts (or restarts) with the strategy and mode saved in [Prefs]. */
    suspend fun start(context: Context): Zapret.Outcome = op(context.applicationContext) {
        val app = context.applicationContext
        val prefs = Prefs(app)
        if (!ensureDeployedLocked(app)) return@op Zapret.Outcome(false, Zapret.Failure.Deploy)
        val r = Zapret.start(prefs.strategyId, prefs.youtubeWs)
        prefs.wantRunning = r.ok
        r
    }

    suspend fun stop(context: Context): Zapret.Outcome = op(context.applicationContext) {
        val prefs = Prefs(context.applicationContext)
        prefs.wantRunning = false
        Zapret.stop()
    }

    /** Tile: flips the real state. Does nothing if the state cannot be read. */
    suspend fun toggle(context: Context): Zapret.Outcome? = op(context.applicationContext) {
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
    suspend fun applyIfRunning(context: Context): Zapret.Outcome? = op(context.applicationContext) {
        if (Zapret.status() !is Zapret.Status.Running) return@op null
        val prefs = Prefs(context.applicationContext)
        Zapret.start(prefs.strategyId, prefs.youtubeWs).also { prefs.wantRunning = it.ok }
    }

    /**
     * Result of [editDomains]. [list] is the list as read back from disk (null if it could not be read);
     * [applied] is the reload/restart of a running zapert, null if it was not running.
     */
    data class DomainEdit(
        val list: List<String>?,
        val readFailed: Boolean = false,
        val writeFailed: Boolean = false,
        val applied: Zapret.Outcome? = null,
    )

    /**
     * Read, change, write the user list in one step under the lock: the change is applied to what is
     * on disk right now, never to an old copy shown on screen, so a failed read can never cost entries.
     * A running nfqws2 re-reads the lists (no restart: YouTube WS connections keep their state).
     */
    suspend fun editDomains(context: Context, change: (List<String>) -> List<String>): DomainEdit = op(context.applicationContext) {
        val current = Zapret.readUserDomains() ?: return@op DomainEdit(null, readFailed = true)
        val next = change(current)
        if (next == current) return@op DomainEdit(current)
        if (!Zapret.writeUserDomains(next)) return@op DomainEdit(Zapret.readUserDomains(), writeFailed = true)
        val saved = Zapret.readUserDomains()
        if (Zapret.status() !is Zapret.Status.Running) return@op DomainEdit(saved)
        var applied = Zapret.reload()
        if (!applied.ok && applied.failure != Zapret.Failure.Busy) {
            val prefs = Prefs(context.applicationContext)
            applied = Zapret.start(prefs.strategyId, prefs.youtubeWs).also { prefs.wantRunning = it.ok }
        }
        DomainEdit(saved, applied = applied)
    }

    /**
     * After boot: start only if the user still wants it and it is not running yet. null = nothing to do.
     * Root or status not available yet (the root manager starts late) is a temporary failure, and a
     * failed attempt never clears [Prefs.wantRunning]: that is the user's wish, not the last result.
     */
    suspend fun autostart(context: Context): Zapret.Outcome? = op(context.applicationContext) {
        val app = context.applicationContext
        val prefs = Prefs(app)
        if (!prefs.autostart || !prefs.wantRunning) return@op null
        if (!Root.available()) return@op Zapret.Outcome(false, Zapret.Failure.Root)
        when (Zapret.status()) {
            is Zapret.Status.Running -> return@op null
            is Zapret.Status.Unknown -> return@op Zapret.Outcome(false, Zapret.Failure.Busy)
            Zapret.Status.Stopped -> Unit
        }
        if (!ensureDeployedLocked(app)) return@op Zapret.Outcome(false, Zapret.Failure.Deploy)
        Zapret.start(prefs.strategyId, prefs.youtubeWs)
    }

    /**
     * Installs an imported Flowseal pack (or, with null, goes back to the bundled one), then puts it on
     * the phone. If zapert runs it is restarted with the new files; a strategy the new pack no longer
     * has falls back to the base one. Returns the restart result, null if it was not running.
     */
    suspend fun setPack(context: Context, pack: PackConverter.Converted?): PackResult = op(context.applicationContext) {
        val app = context.applicationContext
        val prefs = Prefs(app)
        if (pack != null) Pack.install(app, pack) else Pack.clear(app)
        prefs.strategyId = Strategies.orBase(app, prefs.strategyId)
        prefs.workingStrategies = prefs.workingStrategies.filter { id -> Strategies.load(app).any { it.id == id } }.toSet()
        val was = Zapret.status() as? Zapret.Status.Running
        if (was != null && !Zapret.stop().ok) return@op PackResult(deployed = false, restart = null)
        val deployed = Zapret.deploy(app)
        val restart = if (was == null) null
            else Zapret.start(Strategies.orBase(app, was.strategyId), was.youtubeWs).also { prefs.wantRunning = it.ok }
        PackResult(deployed, restart)
    }

    // ---------- strategy picker ----------

    sealed interface PickProgress {
        data object Baseline : PickProgress
        /** Stop was pressed: finishing the current step and putting zapert back. */
        data object Stopping : PickProgress
        data class Testing(val index: Int, val total: Int, val name: String) : PickProgress
    }

    data class PickScore(val id: String, val name: String, val passed: Int, val ms: Long?)

    sealed interface PickResult {
        /** Without the bypass every target already opens: nothing to pick. */
        data object NothingBlocked : PickResult
        data object VpnActive : PickResult
        data class Done(val blocked: List<String>, val scores: List<PickScore>, val cancelled: Boolean) : PickResult
        data class Failed(val outcome: Zapret.Outcome) : PickResult
    }

    /**
     * Tries every strategy against the targets that are blocked without the bypass. Holds the queue for
     * the whole run (the tile and the notification wait), and puts zapert back as it was afterwards.
     */
    suspend fun pickStrategy(
        context: Context,
        progress: (PickProgress) -> Unit,
        cancelled: () -> Boolean,
    ): PickResult = op(context.applicationContext) {
        val app = context.applicationContext
        if (StrategyProbe.vpnActive(app)) return@op PickResult.VpnActive
        val prefs = Prefs(app)
        if (!ensureDeployedLocked(app)) return@op PickResult.Failed(Zapret.Outcome(false, Zapret.Failure.Deploy))
        val was = Zapret.status() as? Zapret.Status.Running
        val user = Zapret.readUserDomains().orEmpty().take(10).map { "https://$it" }
        val targets = (StrategyProbe.DEFAULT_TARGETS + user).distinct()
        try {
            if (was != null) {
                val r = Zapret.stop()
                if (!r.ok) return@op PickResult.Failed(r)
            }
            progress(PickProgress.Baseline)
            val base = probeUnlessCancelled(targets, cancelled)
                ?: return@op PickResult.Done(emptyList(), emptyList(), cancelled = true)
            val blocked = base.filterValues { !it.ok }.keys.toList()
            if (blocked.isEmpty()) return@op PickResult.NothingBlocked
            val all = Strategies.load(app)
            val scores = ArrayList<PickScore>()
            for ((i, s) in all.withIndex()) {
                if (cancelled()) break
                progress(PickProgress.Testing(i + 1, all.size, s.name))
                if (!Zapret.start(s.id, prefs.youtubeWs).ok) {
                    scores += PickScore(s.id, s.name, 0, null)
                    continue
                }
                kotlinx.coroutines.delay(500)
                val hits = probeUnlessCancelled(blocked, cancelled)?.values ?: break
                val ok = hits.filter { it.ok }
                scores += PickScore(s.id, s.name, ok.size, ok.map { it.ms }.average().takeIf { ok.isNotEmpty() }?.toLong())
            }
            PickResult.Done(
                blocked,
                scores.sortedWith(compareByDescending<PickScore> { it.passed }.thenBy { it.ms ?: Long.MAX_VALUE }),
                cancelled(),
            )
        } finally {
            // back to what it was: the strategy that ran before, or off
            if (was != null) Zapret.start(Strategies.orBase(app, was.strategyId), was.youtubeWs).also { prefs.wantRunning = it.ok }
            else Zapret.stop()
        }
    }

    /** Runs the checks, but drops them (and their connections) as soon as Stop is pressed: null then. */
    private suspend fun probeUnlessCancelled(urls: List<String>, cancelled: () -> Boolean) =
        kotlinx.coroutines.coroutineScope {
            val probing = async { StrategyProbe.probeAll(urls) }
            while (probing.isActive && !cancelled()) kotlinx.coroutines.delay(100)
            if (cancelled()) { probing.cancel(); null } else probing.await()
        }

    /** [deployed] false: saved in the app, goes to the phone on the next start. */
    data class PackResult(val deployed: Boolean, val restart: Zapret.Outcome?)

    suspend fun disableModule(): Boolean = op(null) { Zapret.disableModule() }
}
