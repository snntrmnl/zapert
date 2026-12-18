package app.zapert.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.zapert.MainViewModel
import app.zapert.Phase
import app.zapert.R
import app.zapert.UiState
import app.zapert.core.RootManager
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

@Composable
internal fun Dashboard(state: UiState, vm: MainViewModel, onStrategies: () -> Unit) {
    val locked = state.phase == Phase.NoRoot
    val checking = state.phase == Phase.Checking
    var retried by remember { mutableStateOf(false) }
    val askNotification = rememberNotificationAsk(vm)
    val status = stringResource(when (state.phase) {
        Phase.Checking -> R.string.checking_root
        Phase.NoRoot -> R.string.root_required
        Phase.Starting -> R.string.starting
        Phase.Stopping -> R.string.stopping
        Phase.Stopped -> R.string.stopped
        Phase.Running -> R.string.running
    })
    val headline = when (state.phase) {
        Phase.Running -> stringResource(R.string.bypass_running)
        Phase.Stopped -> stringResource(R.string.bypass_stopped)
        else -> status
    }
    BoxWithConstraints(
        Modifier.fillMaxSize().padding(horizontal = Gutter, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val regularHeight = when {
            state.moduleConflict -> 640.dp
            locked -> 510.dp
            else -> 410.dp
        }
        val compact = maxHeight < regularHeight * scale
        val split = !checking && (state.moduleConflict || locked) && maxWidth >= 440.dp && maxHeight < 340.dp * scale
        val tight = maxHeight < (if (state.moduleConflict) 440.dp else 220.dp) * scale
        val needsRoot = locked || checking
        val power: @Composable () -> Unit = {
            PowerButton(state, status, compact) {
                // First time on: ask for the notification permission once (Android 13+).
                if (!state.isOn && state.notification) askNotification(false)
                vm.toggle()
            }
        }
        val summary: @Composable () -> Unit = {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                AnimatedContent(
                    if (tight) status else headline,
                    transitionSpec = { fadeIn(tween(190)) togetherWith fadeOut(tween(100)) },
                    label = "status",
                ) {
                    Text(
                        it, style = if (compact) Label else Display, textAlign = TextAlign.Center,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
                if (needsRoot) {
                    Spacer(Modifier.height(if (compact) 4.dp else 10.dp))
                    Hint(when {
                        checking -> rootText(state.rootManager, R.string.root_prompt, R.string.root_prompt_generic)
                        retried -> rootText(state.rootManager, R.string.root_denied, R.string.root_denied_generic)
                        else -> stringResource(R.string.root_explanation)
                    })
                } else {
                    StrategyLink(state, compact, onStrategies)
                    if (state.isOn) Uptime(state.runningSince, compact)
                }
            }
        }
        val controls: @Composable () -> Unit = {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                // Root can be revoked while a conflict is still reported. Keep the
                // warning visible and reserve the action area for retrying root.
                if (state.moduleConflict && needsRoot) {
                    ConflictTitle(Modifier.panel(colors.errorContainer).padding(horizontal = 12.dp, vertical = 6.dp))
                    Spacer(Modifier.height(6.dp))
                }
                if (compact) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        power()
                        summary()
                    }
                } else {
                    power()
                    Spacer(Modifier.height(24.dp))
                    summary()
                }
                if (!tight && !needsRoot) {
                    state.NextStrategyHint()
                    if (state.phase == Phase.Stopped) Hint(stringResource(R.string.tap_to_start))
                }
                AnimatedVisibility(visible = state.showRunningStrategy) {
                    Packets(state.packets, state.packetHistory, compact)
                }
            }
        }
        val support: @Composable () -> Unit = {
            if (locked) {
                RootHelp(state.rootManager, enabled = !state.busy, compact = compact) {
                    retried = true
                    vm.retryRoot()
                }
            } else if (state.moduleConflict && !checking) {
                Conflict(state.acceptsCommands, vm::disableModule, compact)
            }
        }
        if (split) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) { controls() }
                Column(Modifier.weight(1f)) { support() }
            }
        } else {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(if (compact) 10.dp else 24.dp),
            ) {
                val warningFirst = state.moduleConflict && !needsRoot && !compact
                if (warningFirst) support()
                controls()
                if (!warningFirst) support()
            }
        }
    }
}

@Composable
private fun Hint(text: String) {
    Text(text, style = Body, color = colors.onSurfaceVariant, textAlign = TextAlign.Center)
}

@Composable
private fun Uptime(since: Long?, compact: Boolean) {
    if (since == null) {
        Hint(stringResource(R.string.bypass))
        return
    }
    val owner = LocalLifecycleOwner.current
    var seconds by remember(since) { mutableLongStateOf((System.currentTimeMillis() - since).coerceAtLeast(0) / 1000) }
    LaunchedEffect(owner, since) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (isActive) {
                val elapsed = (System.currentTimeMillis() - since).coerceAtLeast(0)
                seconds = elapsed / 1000
                delay(1000 - elapsed % 1000)
            }
        }
    }
    Text(
        stringResource(R.string.uptime, seconds / 3600, seconds / 60 % 60, seconds % 60),
        color = colors.onSurfaceVariant, style = (if (compact) Small else Body).copy(fontFeatureSettings = "tnum"),
        textAlign = TextAlign.Center,
    )
}

@Composable
private fun RootHelp(manager: RootManager, enabled: Boolean, compact: Boolean, retry: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().panel().padding(if (compact) 10.dp else 18.dp),
        verticalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 16.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (!compact) Symbol(Glyph.Key, colors.secondary, 22.dp)
            Text(rootText(manager, R.string.root_path_fmt, R.string.root_path_generic), style = if (compact) Small else Label)
        }
        Text(
            stringResource(R.string.grant_root, stringResource(R.string.app_name)),
            Modifier.weight(1f, fill = false), color = colors.onSurfaceVariant,
            style = if (compact) Small else Body, overflow = TextOverflow.Ellipsis,
        )
        Action(stringResource(R.string.retry), retry, Glyph.Refresh, enabled = enabled)
    }
}

/** Names the phone's root manager when known, else a generic hint. */
@Composable
private fun rootText(manager: RootManager, named: Int, generic: Int): String =
    manager.title?.let { stringResource(named, it) } ?: stringResource(generic)

internal val UiState.showRunningStrategy: Boolean
    get() = isOn || phase == Phase.Stopping

@Composable
internal fun UiState.displayStrategy(): String =
    if (showRunningStrategy) runningStrategy?.name ?: runningStrategyId ?: stringResource(R.string.unknown_strategy)
    else selectedStrategy?.name ?: selectedStrategyId

@Composable
internal fun UiState.NextStrategyHint() {
    if (showRunningStrategy && runningStrategyId != selectedStrategyId) {
        Text(stringResource(R.string.next_start, selectedStrategy?.name ?: selectedStrategyId), style = Small)
    }
}

@Composable
private fun StrategyLink(state: UiState, compact: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.heightIn(min = 48.dp).clip(CardShape)
            .clickable(role = Role.Button, onClickLabel = stringResource(R.string.strategy), onClick = onClick)
            .padding(horizontal = if (compact) 4.dp else 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            state.displayStrategy(), Modifier.weight(1f, fill = false),
            style = if (compact) Small else Label, color = colors.onSurfaceVariant, textAlign = TextAlign.Center,
            maxLines = if (compact) 1 else 2, overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.width(4.dp))
        Symbol(Glyph.Next, colors.onSurfaceVariant, 18.dp)
    }
}

@Composable
private fun Packets(total: Long, history: List<Long>, compact: Boolean) {
    BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        // The column above has already measured the status, strategy and uptime.
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        if (compact || maxHeight < 136.dp * scale) {
            Text(
                stringResource(R.string.packets) + "  " + stringResource(R.string.packet_total, total),
                Modifier.padding(top = 4.dp), style = Small, textAlign = TextAlign.Center,
            )
        } else {
            val chart = maxHeight >= 244.dp * scale
            val hint = maxHeight >= 306.dp * scale && maxWidth >= 310.dp * scale
            PacketCard(total, history, chart, hint)
        }
    }
}

@Composable
private fun PacketCard(total: Long, history: List<Long>, chart: Boolean, hint: Boolean) {
    Column(Modifier.padding(top = 20.dp).fillMaxWidth().panel().padding(horizontal = 18.dp, vertical = 16.dp)) {
        Text(stringResource(R.string.packets), style = Small, color = colors.onSurfaceVariant)
        FlowRow(
            Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                stringResource(R.string.packet_total, total),
                style = Title.copy(fontFeatureSettings = "tnum"),
            )
            history.lastOrNull()?.let { latest ->
                Row(
                    Modifier.align(Alignment.CenterVertically),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Symbol(Glyph.Pulse, colors.primary, 18.dp)
                    Text(stringResource(R.string.packet_interval, latest), color = colors.primary, style = Small)
                }
            }
        }
        if (!chart) return@Column
        Spacer(Modifier.height(14.dp))
        Histogram(history)
        Spacer(Modifier.height(8.dp))
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val ticks = listOf(R.string.two_minutes_ago, R.string.one_minute_ago, R.string.now).map { stringResource(it) }
            val style = Small.copy(fontSize = 12.sp, lineHeight = 16.sp)
            val showMiddle = labelsFit(ticks, style, maxWidth / 3 - 10.dp)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                ticks.forEachIndexed { index, text ->
                    if (index != 1 || showMiddle) Text(text, color = colors.onSurfaceVariant, style = style)
                }
            }
        }
        if (hint) {
            Spacer(Modifier.height(10.dp))
            Text(stringResource(R.string.packets_hint), style = Small, color = colors.onSurfaceVariant)
        }
    }
}

@Composable
private fun Histogram(history: List<Long>) {
    val peak = history.maxOrNull() ?: 0L
    val description = if (history.isEmpty()) stringResource(R.string.no_samples)
        else pluralStringResource(R.plurals.peak_packets, peak.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(), peak)
    val bar = colors.primary
    val dot = colors.outline.copy(alpha = .46f)
    Canvas(Modifier.fillMaxWidth().height(62.dp).semantics { contentDescription = description }) {
        val step = size.width / 60f
        val stroke = step * .58f
        val base = size.height - stroke / 2f
        repeat(60) { index ->
            val x = (index + .5f) * step
            val n = history.getOrNull(index - 60 + history.size) ?: 0L
            val start = Offset(x, base)
            if (n == 0L) {
                drawCircle(dot, stroke / 2, start)
            } else {
                val height = ((base - stroke / 2) * n / peak).coerceAtLeast(1.dp.toPx())
                drawLine(bar, start, Offset(x, base - height), stroke, StrokeCap.Round)
            }
        }
    }
}
