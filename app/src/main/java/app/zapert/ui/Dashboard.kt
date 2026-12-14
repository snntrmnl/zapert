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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.zapert.MainViewModel
import app.zapert.Phase
import app.zapert.R
import app.zapert.core.RootManager
import app.zapert.UiState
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
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val largeText = (LocalDensity.current.fontScale - 1f).coerceIn(0f, 1f)
        val reserved = if (locked || checking) 310.dp + 156.dp * largeText else 394.dp + 106.dp * largeText
        val diameter = minOf(maxWidth - Gutter * 2, (maxHeight - reserved).coerceIn(196.dp, 324.dp))
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).heightIn(min = maxHeight)
                .padding(horizontal = Gutter, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (state.moduleConflict) {
                Conflict(state.acceptsCommands, vm::disableModule)
                Spacer(Modifier.height(12.dp))
            }
            Spacer(Modifier.weight(1f))
            Signal(diameter, state.phase, status, state.acceptsCommands) {
                // first time on: ask for the notification permission once (Android 13+)
                if (!state.isOn && state.notification) askNotification(false)
                vm.toggle()
            }
            Spacer(Modifier.height(6.dp))
            AnimatedContent(
                status,
                transitionSpec = { fadeIn(tween(190)) togetherWith fadeOut(tween(100)) },
                label = "status",
            ) {
                Text(
                    it, style = Display, textAlign = TextAlign.Center,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
            Spacer(Modifier.height(6.dp))
            when (state.phase) {
                Phase.Running -> Uptime(state.runningSince)
                Phase.Stopped -> Hint(stringResource(R.string.tap_to_start))
                Phase.Starting -> Hint(state.selectedStrategy?.name.orEmpty())
                Phase.Stopping -> Hint(state.runningStrategy?.name.orEmpty())
                Phase.NoRoot -> Hint(if (retried) rootText(state.rootManager, R.string.root_denied, R.string.root_denied_generic) else stringResource(R.string.root_explanation))
                Phase.Checking -> Hint(rootText(state.rootManager, R.string.root_prompt, R.string.root_prompt_generic))
            }
            Spacer(Modifier.height(if (locked) 30.dp else 22.dp))
            Spacer(Modifier.weight(1f))
            if (locked) {
                RootHelp(state.rootManager, enabled = !state.busy) {
                    retried = true
                    vm.retryRoot()
                }
            } else if (!checking) {
                StrategyLink(state, onStrategies)
                AnimatedVisibility(visible = state.showRunningStrategy) {
                    Column {
                        Spacer(Modifier.height(12.dp))
                        Packets(state.packets, state.packetHistory)
                    }
                }
            }
            Spacer(Modifier.weight(if (locked || checking) 2f else .45f))
        }
    }
}

@Composable
private fun Hint(text: String) {
    Text(text, style = Body, color = colors.onSurfaceVariant, textAlign = TextAlign.Center)
}

@Composable
private fun Uptime(since: Long?) {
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
        color = colors.primary, style = Body.copy(fontFeatureSettings = "tnum"), textAlign = TextAlign.Center,
    )
}

@Composable
private fun RootHelp(manager: RootManager, enabled: Boolean, retry: () -> Unit) {
    Column(Modifier.fillMaxWidth().panel().padding(18.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Symbol(Glyph.Key, colors.secondary, 22.dp)
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(rootText(manager, R.string.root_path_fmt, R.string.root_path_generic), style = Label)
                Text(stringResource(R.string.grant_root, stringResource(R.string.app_name)), color = colors.onSurfaceVariant)
            }
        }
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
private fun StrategyLink(state: UiState, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().panel().clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Badge(colors.tertiary) { Symbol(Glyph.Layers, colors.tertiary) }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(stringResource(R.string.strategy), style = Small, color = colors.onSurfaceVariant)
            Text(state.displayStrategy(), style = Heading)
            state.NextStrategyHint()
        }
        Symbol(Glyph.Next, colors.onSurfaceVariant, 21.dp)
    }
}

@Composable
private fun Packets(total: Long, history: List<Long>) {
    Column(Modifier.fillMaxWidth().panel().padding(horizontal = 18.dp, vertical = 16.dp)) {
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
        Spacer(Modifier.height(10.dp))
        Text(stringResource(R.string.packets_hint), style = Small, color = colors.onSurfaceVariant)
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
        val gradient = Brush.verticalGradient(listOf(bar, bar.copy(alpha = .48f)))
        repeat(60) { index ->
            val x = (index + .5f) * step
            val n = history.getOrNull(index - 60 + history.size) ?: 0L
            val start = Offset(x, base)
            if (n == 0L) {
                drawCircle(dot, stroke / 2, start)
            } else {
                val height = ((base - stroke / 2) * n / peak).coerceAtLeast(1.dp.toPx())
                drawLine(gradient, start, Offset(x, base - height), stroke, StrokeCap.Round)
            }
        }
    }
}
