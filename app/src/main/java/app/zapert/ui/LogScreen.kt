package app.zapert.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.zapert.Phase
import app.zapert.R
import app.zapert.UiState

@Composable
internal fun LogScreen(state: UiState, refresh: () -> Unit, home: () -> Unit) {
    val access = state.phase != Phase.NoRoot && state.phase != Phase.Checking
    val enabled = state.acceptsCommands
    Column(
        Modifier.fillMaxSize().padding(start = Gutter, end = Gutter, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (access) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.process_name), style = Heading)
                    state.pid?.let { Text(stringResource(R.string.process_id, it), style = Mono, color = colors.onSurfaceVariant) }
                }
                IconKey(
                    Glyph.Refresh, stringResource(R.string.refresh), refresh, enabled,
                    color = colors.onPrimaryContainer, background = colors.primaryContainer,
                )
            }
        }
        when {
            !access -> Box(Modifier.verticalScroll(rememberScrollState())) {
                AccessNotice(state.phase, stringResource(R.string.log_root, stringResource(R.string.app_name)), home)
            }
            state.log.isBlank() -> Box(Modifier.verticalScroll(rememberScrollState())) {
                EmptyView(Glyph.Log, stringResource(R.string.no_log), stringResource(R.string.log_hint))
            }
            else -> LogText(state.log, Modifier.fillMaxSize().panel())
        }
    }
}

@Composable
private fun LogText(text: String, modifier: Modifier) {
    val scroll = rememberScrollState()
    LaunchedEffect(text) { scroll.scrollTo(scroll.maxValue) }
    Box(modifier.padding(16.dp)) {
        SelectionContainer(Modifier.verticalScroll(scroll)) {
            Text(text, style = Mono, color = colors.onSurface)
        }
    }
}

@Composable
internal fun FailureDialog(log: String, onClose: () -> Unit) {
    OpusDialog(stringResource(R.string.startup_failed), onClose) {
        Text(stringResource(R.string.startup_log), color = colors.error, style = Label)
        LogText(
            log.ifBlank { stringResource(R.string.no_log) },
            Modifier.fillMaxWidth().heightIn(max = 380.dp).background(colors.surface, KeyShape),
        )
        Action(stringResource(R.string.close), onClose)
    }
}
