package app.zapert

import android.app.Application
import android.net.Uri
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.zapert.core.AppLanguage
import app.zapert.core.AppLocale
import app.zapert.core.Controller
import app.zapert.core.Pack
import app.zapert.core.PickService
import app.zapert.core.PickState
import app.zapert.core.PackConverter
import app.zapert.core.Prefs
import app.zapert.core.Root
import app.zapert.core.RootManager
import app.zapert.core.StatusNotification
import app.zapert.core.Strategies
import app.zapert.core.Strategy
import app.zapert.core.ThemeMode
import app.zapert.core.Zapret
import app.zapert.core.ZapretTileService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** What the strategy-pack dialog shows. */
sealed interface PackDialog {
    data class Offer(val release: Pack.Release) : PackDialog
    data class Message(val text: String) : PackDialog
}

enum class Phase {
    /** First check of root and status, nothing known yet. */
    Checking,
    /** su is missing or the user denied root. */
    NoRoot,
    Stopped,
    Starting,
    Running,
    Stopping,
}

data class UiState(
    val phase: Phase = Phase.Checking,
    val strategies: List<Strategy> = emptyList(),
    /** Strategy picked by the user (used on the next start). */
    val selectedStrategyId: String = Prefs.DEFAULT_STRATEGY,
    /** Strategy nfqws2 is running with right now, null when stopped. */
    val runningStrategyId: String? = null,
    /** Flowseal's YouTube WS profile; off by default (costs CPU on the phone, see Prefs.youtubeWs). */
    val youtubeWs: Boolean = false,
    val autostart: Boolean = true,
    /** "zapert is on" notification in the shade (setting). */
    val notification: Boolean = true,
    /** The system lets the app post notifications (permission on 13+, app switch). */
    val notificationAllowed: Boolean = true,
    /** Packets handled since start. */
    val packets: Long = 0,
    /** Packets per 2 s (normalized to the real time between reads), newest last, at most 60 values. */
    val packetHistory: List<Long> = emptyList(),
    /** epoch millis when nfqws2 started, null when stopped. */
    val runningSince: Long? = null,
    val pid: Int? = null,
    /** Tail of zapert.log (nfqws2 output + script messages). */
    val log: String = "",
    /** Last failure (what happened + log tail), shown until clearError(). */
    val error: String? = null,
    /** The old zapret-opus KernelSU module is enabled too and would double-process traffic. */
    val moduleConflict: Boolean = false,
    /** Extra domains from list-general-user.txt. */
    val userDomains: List<String> = emptyList(),
    /** A root command is in flight; disable controls that would start another one. */
    val busy: Boolean = false,
    /** Strategies the user marked as working on their network (no built-in recommendation). */
    val workingStrategyIds: Set<String> = emptySet(),
    val theme: ThemeMode = ThemeMode.System,
    /** Material You colors from the wallpaper; only offered when [dynamicColorAvailable]. */
    val dynamicColor: Boolean = false,
    val dynamicColorAvailable: Boolean = android.os.Build.VERSION.SDK_INT >= 31,
    val language: AppLanguage = AppLanguage.System,
    /** Flowseal pack in use (bundled or imported). */
    val pack: Pack.Info? = null,
    /** A pack import, update check or download is running. */
    val packBusy: Boolean = false,
    val packDialog: PackDialog? = null,
    val pick: PickState? = null,
    /** The phone's root manager, to name it in hints; Unknown gives generic ones. */
    val rootManager: RootManager = RootManager.Unknown,
) {
    val selectedStrategy get() = strategies.firstOrNull { it.id == selectedStrategyId }
    val runningStrategy get() = strategies.firstOrNull { it.id == runningStrategyId }
    val isOn get() = phase == Phase.Running
}

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = Prefs(app)
    private val _state = MutableStateFlow(
        UiState(
            strategies = Strategies.load(app),
            selectedStrategyId = prefs.strategyId,
            youtubeWs = prefs.youtubeWs,
            autostart = prefs.autostart,
            notification = prefs.notification,
            notificationAllowed = StatusNotification.allowed(app),
            workingStrategyIds = prefs.workingStrategies,
            theme = prefs.theme,
            dynamicColor = prefs.dynamicColor,
            language = AppLocale.current(app),
            pack = Pack.info(app),
        )
    )
    val state: StateFlow<UiState> = _state.asStateFlow()

    private var polling: Job? = null
    private var lastPackets = -1L
    private var lastPacketsAt = 0L
    /** Running/stopped as last pushed to the notification; it is touched only when that changes. */
    private var notifiedRunning: Boolean? = null

    init {
        AppLocale.migrate(app)
        viewModelScope.launch { initialCheck() }
        // the tile or the boot job changed something: show it
        viewModelScope.launch { Controller.version.drop(1).collect { refreshStatus() } }
        followPicker()
    }

    private suspend fun initialCheck() {
        _state.update { it.copy(phase = Phase.Checking) }
        val manager = RootManager.detect(getApplication())
        _state.update { it.copy(rootManager = manager) }
        if (!Root.available()) {
            _state.update { it.copy(phase = Phase.NoRoot) }
            return
        }
        if (!Controller.ensureDeployed(getApplication())) {
            _state.update { it.copy(error = text(R.string.err_deploy)) }
        }
        _state.update { it.copy(moduleConflict = Zapret.moduleActive() == true) }
        loadDomains()
        refreshStatus()
        refreshLog()
    }

    private suspend fun loadDomains() {
        Zapret.readUserDomains()?.let { list ->
            _state.update { it.copy(userDomains = list) }
        }
    }

    /** Call from onStart/onStop of the activity: polls status and packets only while visible. */
    fun setForeground(visible: Boolean) {
        polling?.cancel()
        if (!visible) return
        // the app was away: the next counter read must not count the whole absence as 2 seconds
        lastPackets = -1
        val allowed = StatusNotification.allowed(getApplication())
        val allowedChanged = allowed != _state.value.notificationAllowed
        _state.update { it.copy(language = AppLocale.current(getApplication()), notificationAllowed = allowed) }
        // back from the system notification settings
        if (allowedChanged) viewModelScope.launch { Controller.syncNotification(getApplication()) }
        polling = viewModelScope.launch {
            while (isActive) {
                val p = _state.value.phase
                if (p == Phase.Running || p == Phase.Stopped) refreshStatus()
                delay(2_000)
            }
        }
    }

    private suspend fun refreshStatus() {
        if (_state.value.phase == Phase.NoRoot) return
        val s = Zapret.status()
        // zapert may stop on its own (watchdog gave up): keep the notification true to the state
        if (s !is Zapret.Status.Unknown && notifiedRunning != (s is Zapret.Status.Running)) {
            notifiedRunning = s is Zapret.Status.Running
            StatusNotification.sync(getApplication(), s)
        }
        when (s) {
            is Zapret.Status.Unknown -> {
                // keep what we showed unless root itself is gone
                if (!Root.available()) _state.update { it.copy(phase = Phase.NoRoot) }
            }
            Zapret.Status.Stopped -> {
                lastPackets = -1
                _state.update { st ->
                    if (st.phase == Phase.Starting || st.phase == Phase.Stopping) st
                    else st.copy(phase = Phase.Stopped, runningStrategyId = null, runningSince = null, pid = null,
                        packets = 0, packetHistory = emptyList())
                }
            }
            is Zapret.Status.Running -> {
                val packets = Zapret.packets()
                val now = SystemClock.elapsedRealtime()
                var point: Long? = null
                if (packets != null) {
                    if (lastPackets >= 0 && packets >= lastPackets && now > lastPacketsAt) {
                        point = (packets - lastPackets) * 2_000 / (now - lastPacketsAt)
                    }
                    lastPackets = packets; lastPacketsAt = now
                }
                _state.update { st ->
                    if (st.phase == Phase.Starting || st.phase == Phase.Stopping) return@update st
                    val sameRun = st.runningSince == s.since
                    val history = if (sameRun) st.packetHistory else emptyList()
                    st.copy(
                        phase = Phase.Running,
                        runningStrategyId = s.strategyId,
                        runningSince = s.since,
                        pid = s.pid,
                        packets = packets ?: st.packets,
                        packetHistory = if (point != null) (history + point).takeLast(60) else history,
                    )
                }
            }
        }
    }

    private fun text(id: Int, vararg args: Any): String =
        AppLocale.localized(getApplication()).getString(id, *args)

    private fun failureText(o: Zapret.Outcome): String {
        val what = text(
            when (o.failure) {
                Zapret.Failure.Deploy -> R.string.err_deploy
                Zapret.Failure.Strategy -> R.string.err_strategy
                Zapret.Failure.Nfqws -> R.string.err_nfqws
                Zapret.Failure.Rules -> R.string.err_rules
                Zapret.Failure.Busy -> R.string.err_busy
                Zapret.Failure.OldProcess -> R.string.err_old_process
                Zapret.Failure.Root -> R.string.err_root
                Zapret.Failure.Unknown, null -> R.string.err_unknown
            }
        )
        return if (o.log.isBlank()) what else what + "\n\n" + o.log.trim()
    }

    fun toggle() {
        if (_state.value.isOn) stop() else start()
    }

    fun start() = launchBusy {
        _state.update { it.copy(phase = Phase.Starting, error = null) }
        val r = Controller.start(getApplication())
        lastPackets = -1
        _state.update { it.copy(phase = Phase.Stopped, packetHistory = emptyList(), error = if (r.ok) null else failureText(r)) }
        refreshStatus()
        refreshLog()
    }

    fun stop() = launchBusy {
        _state.update { it.copy(phase = Phase.Stopping, error = null) }
        val r = Controller.stop(getApplication())
        _state.update { it.copy(phase = Phase.Stopped, error = if (r.ok) null else failureText(r)) }
        refreshStatus()
        refreshLog()
    }

    /** Picks a strategy; if zapert is running it restarts with it right away. */
    fun selectStrategy(id: String) {
        if (_state.value.strategies.none { it.id == id }) return
        prefs.strategyId = id
        _state.update { it.copy(selectedStrategyId = id) }
        if (_state.value.isOn && _state.value.runningStrategyId != id) applyRunning()
    }

    // ---------- strategy picker ----------
    // It runs in PickService (a foreground service: survives minimizing); the screen follows its state.

    private var pickHoldsBusy = false

    private fun followPicker() = viewModelScope.launch {
        PickService.state.collect { p ->
            val running = p is PickState.Running
            _state.update { st ->
                val busy = when {
                    running && !pickHoldsBusy -> true
                    !running && pickHoldsBusy -> false
                    else -> st.busy
                }
                st.copy(pick = p, busy = busy)
            }
            val wasHolding = pickHoldsBusy
            pickHoldsBusy = running
            if (wasHolding && !running) refreshStatus()
        }
    }

    fun pickStrategy() {
        if (_state.value.busy || _state.value.packBusy || _state.value.pick != null) return
        PickService.start(getApplication())
    }

    fun cancelPick() = PickService.stop(getApplication())

    fun closePick() = PickService.clear()

    /** Marks [ids] as working and selects [best] (applied at once if the bypass runs). */
    fun applyPick(ids: Set<String>, best: String?) {
        val set = prefs.workingStrategies + ids
        prefs.workingStrategies = set
        _state.update { it.copy(workingStrategyIds = set) }
        PickService.clear()
        best?.let(::selectStrategy)
    }

    // ---------- Flowseal strategy packs ----------

    fun importPackZip(uri: Uri) = importPack {
        getApplication<Application>().contentResolver.openInputStream(uri)?.use { Pack.readZip(it) }
            ?: throw java.io.IOException("cannot open")
    }

    fun importPackFolder(uri: Uri) = importPack { Pack.readTree(getApplication(), uri) }

    private fun importPack(read: suspend () -> Map<String, ByteArray>) = packJob {
        val files = try {
            withContext(Dispatchers.IO) { read() }
        } catch (e: PackConverter.PackError) {
            return@packJob packError(e)
        } catch (e: Exception) {
            return@packJob packMessage(text(R.string.pack_err_read))
        }
        installPack(files)
    }

    /** Looks up the latest Flowseal release on GitHub and offers it if it differs from the current pack. */
    fun checkPackUpdate() = packJob {
        val r = Pack.latestRelease().getOrElse { e -> return@packJob packMessage(networkError(e)) }
        val current = _state.value.pack?.version
        if (r.version == current) packMessage(text(R.string.pack_up_to_date, r.version))
        else _state.update { it.copy(packDialog = PackDialog.Offer(r)) }
    }

    fun acceptPackUpdate(release: Pack.Release) = packJob {
        _state.update { it.copy(packDialog = null) }
        val files = try {
            Pack.download(release)
        } catch (e: PackConverter.PackError) {
            return@packJob packError(e)
        } catch (e: Exception) {
            return@packJob packMessage(networkError(e))
        }
        installPack(files)
    }

    fun resetPack() = packJob {
        val r = Controller.setPack(getApplication(), null)
        afterPack()
        packMessage(listOfNotNull(text(R.string.pack_reset_done, Pack.BUNDLED_VERSION), packResultNote(r)).joinToString("\n\n"))
    }

    fun dismissPackDialog() = _state.update { it.copy(packDialog = null) }

    private suspend fun installPack(files: Map<String, ByteArray>) {
        val converted = try {
            withContext(Dispatchers.Default) { PackConverter.convert(files) }
        } catch (e: PackConverter.PackError) {
            return packError(e)
        }
        val r = try {
            Controller.setPack(getApplication(), converted)
        } catch (e: Exception) {
            return packMessage(text(R.string.pack_err_save))
        }
        afterPack()
        val done = text(R.string.pack_installed, converted.version, converted.strategies.size)
        packMessage(listOfNotNull(done, packResultNote(r)).joinToString("\n\n"))
    }

    private fun packResultNote(r: Controller.PackResult): String? = when {
        r.restart != null && !r.restart.ok -> failureText(r.restart)
        !r.deployed -> text(R.string.pack_on_next_start)
        else -> null
    }

    /** Strategies, selection and marks may have changed with the pack. */
    private suspend fun afterPack() {
        val app = getApplication<Application>()
        _state.update {
            it.copy(
                strategies = Strategies.load(app),
                selectedStrategyId = prefs.strategyId,
                workingStrategyIds = prefs.workingStrategies,
                pack = Pack.info(app),
            )
        }
        refreshStatus()
    }

    private fun packError(e: PackConverter.PackError) = packMessage(
        when (e.kind) {
            PackConverter.PackError.Kind.NotAPack -> text(R.string.pack_err_not_a_pack)
            PackConverter.PackError.Kind.NoBase -> text(R.string.pack_err_not_a_pack)
            PackConverter.PackError.Kind.Compat -> text(R.string.pack_err_compat, e.detail, PackConverter.ENGINE_COMPAT)
            PackConverter.PackError.Kind.TooBig -> text(R.string.pack_err_too_big)
            PackConverter.PackError.Kind.Invalid -> text(R.string.pack_err_invalid, e.detail)
        }
    )

    /** "Could not reach GitHub" plus the short technical reason, for a bug report. */
    private fun networkError(e: Throwable) =
        text(R.string.pack_err_network) + "\n\n" + (e.message?.take(160) ?: e.javaClass.simpleName)

    private fun packMessage(t: String) = _state.update { it.copy(packDialog = PackDialog.Message(t)) }

    private fun packJob(block: suspend () -> Unit) {
        if (_state.value.packBusy || _state.value.busy) return
        _state.update { it.copy(packBusy = true) }
        viewModelScope.launch {
            try { block() } finally {
                _state.update { it.copy(packBusy = false) }
                ZapretTileService.requestUpdate(getApplication())
            }
        }
    }

    fun setYoutubeWs(on: Boolean) {
        prefs.youtubeWs = on
        _state.update { it.copy(youtubeWs = on) }
        if (_state.value.isOn) applyRunning()
    }

    private fun applyRunning() = launchBusy {
        _state.update { it.copy(phase = Phase.Starting, error = null) }
        val r = Controller.applyIfRunning(getApplication())
        lastPackets = -1
        _state.update { it.copy(phase = Phase.Stopped, error = if (r == null || r.ok) null else failureText(r)) }
        refreshStatus()
        refreshLog()
    }

    fun setAutostart(on: Boolean) {
        prefs.autostart = on
        _state.update { it.copy(autostart = on) }
    }

    fun setNotification(on: Boolean) {
        prefs.notification = on
        _state.update { it.copy(notification = on) }
        // off: gone at once, no root needed; on: shown once the real state is known
        if (!on) StatusNotification.cancel(getApplication())
        else if (_state.value.phase != Phase.NoRoot && StatusNotification.allowed(getApplication())) {
            viewModelScope.launch { Controller.syncNotification(getApplication()) }
        }
    }

    val notificationAsked get() = prefs.notificationAsked
    fun markNotificationAsked() { prefs.notificationAsked = true }

    /** Result of the Android 13+ permission dialog. */
    fun onNotificationPermission(granted: Boolean) {
        _state.update { it.copy(notificationAllowed = StatusNotification.allowed(getApplication())) }
        if (granted) viewModelScope.launch { Controller.syncNotification(getApplication()) }
    }

    fun refreshLog() {
        viewModelScope.launch {
            if (_state.value.phase == Phase.NoRoot) return@launch
            val log = Zapret.readLog()
            _state.update { it.copy(log = log) }
        }
    }

    fun clearError() = _state.update { it.copy(error = null) }

    /** Returns false if the text is not a domain. A running zapert re-reads the list. */
    fun addDomain(text: String): Boolean {
        val d = Zapret.normalizeDomain(text) ?: return false
        if (d in _state.value.userDomains) return true
        saveDomains { if (d in it) it else it + d }
        return true
    }

    fun removeDomain(domain: String) = saveDomains { it - domain }

    private fun saveDomains(change: (List<String>) -> List<String>) = launchBusy {
        val e = Controller.editDomains(getApplication(), change)
        e.list?.let { list -> _state.update { it.copy(userDomains = list) } }
        when {
            e.readFailed -> _state.update { it.copy(error = text(R.string.err_list_read)) }
            e.writeFailed -> _state.update { it.copy(error = text(R.string.err_list_write)) }
            e.applied != null && !e.applied.ok -> _state.update { it.copy(error = failureText(e.applied)) }
        }
        refreshStatus()
    }

    /** Marks / unmarks a strategy as working for this user. */
    fun toggleWorking(id: String) {
        val set = _state.value.workingStrategyIds.let { if (id in it) it - id else it + id }
        prefs.workingStrategies = set
        _state.update { it.copy(workingStrategyIds = set) }
    }

    fun setTheme(mode: ThemeMode) {
        prefs.theme = mode
        _state.update { it.copy(theme = mode) }
    }

    fun setDynamicColor(on: Boolean) {
        prefs.dynamicColor = on
        _state.update { it.copy(dynamicColor = on) }
    }

    /** Changes the app language; the activity is recreated with the new strings. */
    fun setLanguage(language: AppLanguage) {
        prefs.language = language
        AppLocale.apply(getApplication(), language)
        _state.update { it.copy(language = language) }
    }

    /** Disables the old KernelSU module so only the app handles traffic. */
    fun disableModule() = launchBusy {
        if (!Controller.disableModule()) _state.update { it.copy(error = text(R.string.err_module)) }
        _state.update { it.copy(moduleConflict = Zapret.moduleActive() == true) }
    }

    /** After NoRoot: ask for root again (the user may have granted it in the root manager). */
    fun retryRoot() {
        viewModelScope.launch { initialCheck() }
    }

    private fun launchBusy(block: suspend () -> Unit) {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true) }
        viewModelScope.launch {
            try {
                block()
            } finally {
                _state.update { it.copy(busy = false) }
                ZapretTileService.requestUpdate(getApplication())
            }
        }
    }
}
