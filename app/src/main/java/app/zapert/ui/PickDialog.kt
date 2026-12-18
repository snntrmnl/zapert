package app.zapert.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.zapert.MainViewModel
import app.zapert.R
import app.zapert.UiState
import app.zapert.core.Controller.PickProgress
import app.zapert.core.Controller.PickResult
import app.zapert.core.PickState

/** Progress of the strategy picker, then its result with the strategies to mark as working. */
@Composable
internal fun PickDialog(pick: PickState, state: UiState, vm: MainViewModel) {
    val running = pick is PickState.Running
    OpusDialog(stringResource(R.string.pick_title), onDismiss = { if (!running) vm.closePick() }) {
        when (pick) {
            is PickState.Running -> Running(pick.progress, vm)
            is PickState.Finished -> Finished(pick.result, state, vm)
        }
    }
}

@Composable
private fun ColumnScope.Running(p: PickProgress?, vm: MainViewModel) {
    Text(stringResource(R.string.pick_note), style = Small, color = colors.onSurfaceVariant)
    Text(
        when (p) {
            null, PickProgress.Baseline -> stringResource(R.string.pick_baseline)
            PickProgress.Stopping -> stringResource(R.string.pick_stopping)
            is PickProgress.Testing -> stringResource(R.string.pick_testing, p.name, p.index, p.total)
        },
        style = Body,
    )
    if (p is PickProgress.Testing) {
        LinearProgressIndicator(
            progress = { p.index.toFloat() / p.total }, modifier = Modifier.fillMaxWidth(),
            trackColor = colors.outlineVariant,
        )
    } else {
        LinearProgressIndicator(Modifier.fillMaxWidth(), trackColor = colors.outlineVariant)
    }
    if (p != PickProgress.Stopping) {
        Action(stringResource(R.string.pick_cancel), vm::cancelPick)
    }
}

@Composable
private fun ColumnScope.Finished(r: PickResult, state: UiState, vm: MainViewModel) {
    when (r) {
        PickResult.NothingBlocked -> Message(stringResource(R.string.pick_nothing_blocked), vm)
        PickResult.VpnActive -> Message(stringResource(R.string.pick_vpn), vm)
        is PickResult.Failed -> Message(stringResource(R.string.err_unknown), vm)
        is PickResult.Done -> {
            val total = r.blocked.size
            val best = r.scores.firstOrNull()?.passed ?: 0
            // preselected: the ones that opened the most blocked endpoints (all of them, if any did)
            var chosen by remember(r) { mutableStateOf(r.scores.filter { best > 0 && it.passed == best }.map { it.id }.toSet()) }
            Text(
                stringResource(R.string.pick_blocked, total, r.blocked.joinToString(", ") { it.removePrefix("https://") }),
                style = Small, color = colors.onSurfaceVariant,
            )
            if (r.cancelled) Text(stringResource(R.string.pick_cancelled), style = Small, color = colors.error)
            CardGroup {
                r.scores.forEach { s ->
                    val on = s.id in chosen
                    Row(
                        Modifier.groupRow().heightIn(min = 56.dp)
                            .toggleable(on, enabled = s.passed > 0, role = Role.Checkbox) {
                                chosen = if (it) chosen + s.id else chosen - s.id
                            }.padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(on, onCheckedChange = null, enabled = s.passed > 0)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(s.name, style = Label)
                            Text(
                                if (s.ms != null) stringResource(R.string.pick_score, s.passed, total, s.ms)
                                else stringResource(R.string.pick_score_none, s.passed, total),
                                style = Small, color = colors.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
            Text(stringResource(R.string.pick_limits), style = Small, color = colors.onSurfaceVariant)
            Action(
                stringResource(R.string.pick_apply),
                onClick = { vm.applyPick(chosen, r.scores.firstOrNull { it.id in chosen }?.id) },
                enabled = chosen.isNotEmpty() && state.acceptsPreferences,
            )
            TextButton(onClick = vm::closePick, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                Text(stringResource(R.string.close), style = Body)
            }
        }
    }
}

@Composable
private fun ColumnScope.Message(text: String, vm: MainViewModel) {
    Text(text, style = Body)
    Action(stringResource(R.string.close), vm::closePick)
}
