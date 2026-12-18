package app.zapert.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.zapert.MainViewModel
import app.zapert.Phase
import app.zapert.R
import app.zapert.UiState
import app.zapert.core.Zapret

private enum class DomainError { Duplicate, Invalid, WriteFailed }

@Composable
internal fun SitesScreen(state: UiState, vm: MainViewModel, home: () -> Unit) {
    var draft by rememberSaveable { mutableStateOf("") }
    var problem by rememberSaveable { mutableStateOf<DomainError?>(null) }
    val domainLabel = stringResource(R.string.domain)
    val message = when (problem) {
        DomainError.Duplicate -> stringResource(R.string.domain_exists)
        DomainError.Invalid -> stringResource(R.string.domain_invalid, stringResource(R.string.domain_example))
        DomainError.WriteFailed -> stringResource(R.string.domain_failed)
        null -> null
    }
    var pending by rememberSaveable { mutableStateOf<String?>(null) }
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }
    val focus = LocalFocusManager.current
    val enabled = state.acceptsCommands && pending == null
    val access = state.phase != Phase.NoRoot && state.phase != Phase.Checking
    fun submit() {
        if (!enabled || !vm.state.value.acceptsCommands) return
        val normalized = Zapret.normalizeDomain(draft)
        when {
            normalized in state.userDomains -> problem = DomainError.Duplicate
            !vm.addDomain(draft) -> problem = DomainError.Invalid
            else -> {
                focus.clearFocus()
                pending = normalized
            }
        }
    }

    // addDomain accepts valid input before the asynchronous write has finished.
    LaunchedEffect(pending, state.busy, state.phase) {
        val domain = pending ?: return@LaunchedEffect
        if (vm.state.value.acceptsCommands) {
            if (domain in vm.state.value.userDomains) draft = ""
            else problem = DomainError.WriteFailed
            pending = null
        }
    }
    LazyColumn(
        Modifier.fillMaxWidth().padding(horizontal = Gutter),
        contentPadding = PaddingValues(vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (!access) {
            item { AccessNotice(state.phase, stringResource(R.string.sites_root, stringResource(R.string.app_name)), home) }
        } else {
            item {
                Text(
                    stringResource(R.string.sites_hint),
                    color = colors.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp, bottom = 8.dp),
                )
            }
            item {
                Row(
                    Modifier.fillMaxWidth().background(colors.surfaceContainer, CircleShape)
                        .border(1.dp, if (problem == null) colors.outlineVariant else colors.error, CircleShape)
                        .padding(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BasicTextField(
                        value = draft,
                        onValueChange = { draft = it; problem = null },
                        enabled = enabled,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                            .semantics {
                                contentDescription = domainLabel
                                message?.let { error(it) }
                            }
                            .padding(horizontal = 12.dp, vertical = 13.dp),
                        textStyle = Body.copy(color = colors.onSurface),
                        cursorBrush = SolidColor(colors.primary),
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done,
                            autoCorrectEnabled = false,
                        ),
                        keyboardActions = KeyboardActions(onDone = { submit() }),
                        decorationBox = { field ->
                            if (draft.isEmpty()) Text(stringResource(R.string.domain_example), style = Body, color = colors.onSurfaceVariant)
                            field()
                        },
                    )
                    IconKey(
                        Glyph.Plus, stringResource(R.string.add_domain), ::submit, enabled = enabled,
                        color = colors.onPrimary, background = if (enabled) colors.primary else colors.surfaceContainerHigh,
                    )
                }
                message?.let { Text(it, color = colors.error, style = Small, modifier = Modifier.padding(top = 8.dp)) }
            }
            if (state.userDomains.isEmpty()) {
                item { EmptyView(Glyph.Globe, stringResource(R.string.no_sites), stringResource(R.string.add_site_hint)) }
            } else {
                item {
                    val count = state.userDomains.size
                    Text(
                        pluralStringResource(R.plurals.site_count, count, count), style = Small,
                        color = colors.primary, modifier = Modifier.padding(start = 8.dp, top = 14.dp),
                    )
                }
            }
            items(state.userDomains, key = { it }) { domain ->
                Row(
                    Modifier.fillMaxWidth().animateItem().panel()
                        .padding(start = 16.dp, end = 6.dp, top = 7.dp, bottom = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Symbol(Glyph.Globe, colors.onSurfaceVariant, 20.dp)
                    Spacer(Modifier.width(12.dp))
                    Text(domain, Modifier.weight(1f), style = Label)
                    IconKey(
                        Glyph.Trash, stringResource(R.string.remove_domain, domain), { deleting = domain },
                        enabled, colors.onSurfaceVariant,
                    )
                }
            }
        }
    }
    deleting?.let { domain ->
        OpusDialog(stringResource(R.string.confirm_removal), onDismiss = { deleting = null }) {
            Text(domain, style = Body, color = colors.onSurfaceVariant)
            Action(stringResource(R.string.remove), {
                vm.removeDomain(domain)
                deleting = null
            }, Glyph.Trash, colors.error, colors.onError, enabled)
            Action(
                stringResource(R.string.cancel), { deleting = null },
                color = colors.surfaceContainerHigh, onColor = colors.onSurface,
            )
        }
    }
}
