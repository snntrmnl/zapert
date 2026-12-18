package app.zapert.ui

import androidx.annotation.StringRes
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.zapert.MainViewModel
import app.zapert.PackDialog
import app.zapert.R
import app.zapert.UiState
import app.zapert.core.AppLanguage
import app.zapert.core.ThemeMode

private enum class Picker { Theme, Language }

@StringRes
private fun ThemeMode.label() = when (this) {
    ThemeMode.System -> R.string.theme_system
    ThemeMode.Light -> R.string.theme_light
    ThemeMode.Dark -> R.string.theme_dark
}

@StringRes
private fun AppLanguage.label() = when (this) {
    AppLanguage.System -> R.string.language_system
    AppLanguage.Russian -> R.string.language_russian
    AppLanguage.English -> R.string.language_english
}

@Composable
internal fun SettingsScreen(state: UiState, vm: MainViewModel) {
    var picker by rememberSaveable { mutableStateOf<Picker?>(null) }
    val dismiss = { picker = null }
    val context = LocalContext.current
    val askNotification = rememberNotificationAsk(vm)
    when (picker) {
        Picker.Theme -> ChoiceDialog(
            R.string.theme, ThemeMode.entries, state.theme, ThemeMode::label, dismiss, vm::setTheme,
        )
        Picker.Language -> ChoiceDialog(
            R.string.language, AppLanguage.entries, state.language, AppLanguage::label, dismiss, vm::setLanguage,
        )
        null -> Unit
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = Gutter, vertical = 12.dp),
    ) {
        if (state.moduleConflict) {
            Conflict(state.acceptsCommands, vm::disableModule)
            Spacer(Modifier.height(20.dp))
        }
        SectionLabel(stringResource(R.string.appearance))
        CardGroup {
            SettingLink(Glyph.Theme, R.string.theme, state.theme.label()) { picker = Picker.Theme }
            if (state.dynamicColorAvailable) {
                SettingSwitch(
                    Glyph.Palette, R.string.material_you, R.string.wallpaper_colors,
                    state.dynamicColor, true, vm::setDynamicColor,
                )
            }
            SettingLink(Glyph.Globe, R.string.language, state.language.label()) { picker = Picker.Language }
        }
        Spacer(Modifier.height(24.dp))
        SectionLabel(stringResource(R.string.behavior))
        CardGroup {
            SettingSwitch(
                Glyph.Power, R.string.autostart, R.string.autostart_hint,
                state.autostart, state.acceptsPreferences, vm::setAutostart,
            )
            SettingSwitch(
                Glyph.Bell, R.string.notification, R.string.notification_hint,
                state.notification && state.notificationAllowed, true,
            ) { on ->
                vm.setNotification(on)
                if (on && !state.notificationAllowed) askNotification(true)
            }
            SettingAction(Glyph.Tiles, R.string.qs_tile, stringResource(R.string.qs_tile_hint), true) { addQuickSettingsTile(context) }
            SettingSwitch(
                Glyph.Pulse, R.string.youtube_ws, R.string.youtube_ws_hint,
                state.youtubeWs, state.acceptsPreferences, vm::setYoutubeWs,
            )
        }
        Text(
            stringResource(R.string.youtube_ws_note), style = Small, color = colors.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 12.dp),
        )
        Spacer(Modifier.height(14.dp))
        PackSection(state, vm)
    }
}

/** Flowseal strategy pack: version, update from GitHub, import a zip or folder, back to the bundled one. */
@Composable
private fun PackSection(state: UiState, vm: MainViewModel) {
    val zip = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(vm::importPackZip) }
    val folder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { it?.let(vm::importPackFolder) }
    val enabled = !state.packBusy && !state.busy
    val pack = state.pack

    SectionLabel(stringResource(R.string.pack_section))
    CardGroup {
        val version = pack?.let {
            stringResource(
                if (it.imported) R.string.pack_version_imported else R.string.pack_version_bundled,
                it.version, it.strategyCount,
            )
        }
        SettingAction(Glyph.Refresh, R.string.pack_check, if (state.packBusy) stringResource(R.string.pack_working) else version, enabled) {
            vm.checkPackUpdate()
        }
        SettingAction(Glyph.License, R.string.pack_import_zip, stringResource(R.string.pack_import_zip_hint), enabled) {
            runCatching { zip.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")) }
        }
        SettingAction(Glyph.Layers, R.string.pack_import_folder, stringResource(R.string.pack_import_folder_hint), enabled) {
            runCatching { folder.launch(null) }
        }
        if (pack?.imported == true) {
            SettingAction(Glyph.Back, R.string.pack_reset, stringResource(R.string.pack_reset_hint, app.zapert.core.Pack.BUNDLED_VERSION), enabled) {
                vm.resetPack()
            }
        }
    }

    when (val d = state.packDialog) {
        is PackDialog.Offer -> OpusDialog(stringResource(R.string.pack_offer_title, d.release.version), vm::dismissPackDialog) {
            val mb = if (d.release.size > 0) "%.1f".format(d.release.size / 1048576.0) else "?"
            Text(stringResource(R.string.pack_offer_text, mb), style = Body)
            Action(stringResource(R.string.pack_install), { vm.acceptPackUpdate(d.release) })
            TextButton(onClick = vm::dismissPackDialog, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                Text(stringResource(R.string.cancel), style = Body)
            }
        }
        is PackDialog.Message -> OpusDialog(stringResource(R.string.pack_section), vm::dismissPackDialog) {
            Text(d.text, style = Body)
            Action(stringResource(R.string.close), vm::dismissPackDialog)
        }
        null -> Unit
    }
}

@Composable
private fun SettingAction(icon: Glyph, @StringRes title: Int, summary: String?, enabled: Boolean, onClick: () -> Unit) {
    SettingRow(icon, title, summary, Modifier.clickable(enabled = enabled, role = Role.Button, onClick = onClick)) {
        Symbol(Glyph.Next, if (enabled) colors.onSurfaceVariant else colors.outlineVariant, 20.dp)
    }
}

@Composable
private fun SettingLink(icon: Glyph, @StringRes title: Int, @StringRes value: Int, open: () -> Unit) {
    val inline = LocalDensity.current.fontScale <= 1.3f
    val text = stringResource(value)
    SettingRow(icon, title, if (inline) null else text, Modifier.clickable(role = Role.Button, onClick = open)) {
        if (inline) Text(text, style = Body, color = colors.onSurfaceVariant)
        else Symbol(Glyph.Next, colors.onSurfaceVariant, 20.dp)
    }
}

@Composable
private fun SettingSwitch(
    icon: Glyph,
    @StringRes title: Int,
    @StringRes summary: Int,
    checked: Boolean,
    enabled: Boolean,
    set: (Boolean) -> Unit,
) {
    SettingRow(icon, title, stringResource(summary), Modifier.toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = set)) {
        val accent = LocalAccent.current
        Switch(
            checked = checked, onCheckedChange = null, enabled = enabled,
            colors = SwitchDefaults.colors(
                checkedThumbColor = accent.onColor, checkedTrackColor = accent.color,
                uncheckedThumbColor = colors.onSurfaceVariant, uncheckedTrackColor = colors.surfaceVariant,
                uncheckedBorderColor = Color.Transparent,
            ),
        )
    }
}

@Composable
private fun SettingRow(
    icon: Glyph,
    @StringRes title: Int,
    summary: String?,
    modifier: Modifier,
    trailing: @Composable () -> Unit,
) {
    val large = LocalDensity.current.fontScale > 1.3f
    Column(Modifier.groupRow().then(modifier).padding(horizontal = 16.dp, vertical = 15.dp)) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 34.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!large) Symbol(icon, colors.onSurface, 24.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(stringResource(title), style = Label)
                if (summary != null && !large) Text(summary, style = Small, color = colors.onSurfaceVariant)
            }
            trailing()
        }
        if (summary != null && large) {
            Text(summary, Modifier.padding(top = 6.dp), style = Small, color = colors.onSurfaceVariant)
        }
    }
}

@Composable
private fun <T> ChoiceDialog(
    @StringRes title: Int,
    options: List<T>,
    selection: T,
    label: (T) -> Int,
    dismiss: () -> Unit,
    select: (T) -> Unit,
) {
    OpusDialog(stringResource(title), dismiss) {
        CardGroup(Modifier.selectableGroup()) {
            options.forEach { option ->
                val selected = option == selection
                Row(
                    Modifier.groupRow().heightIn(min = 56.dp)
                        .selectable(selected, role = Role.RadioButton) {
                            dismiss()
                            if (!selected) select(option)
                        }.padding(vertical = 8.dp, horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected, onClick = null)
                    Text(stringResource(label(option)), style = Label)
                }
            }
        }
        TextButton(onClick = dismiss, modifier = Modifier.align(Alignment.End)) {
            Text(stringResource(R.string.cancel), style = Body)
        }
    }
}

@Composable
internal fun ConflictTitle(modifier: Modifier = Modifier, compact: Boolean = true) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Symbol(Glyph.Warning, colors.onErrorContainer)
        Text(stringResource(R.string.conflict), style = if (compact) Body else Heading, color = colors.onErrorContainer)
    }
}

@Composable
internal fun Conflict(enabled: Boolean, disable: () -> Unit, compact: Boolean = false) {
    Column(
        Modifier.fillMaxWidth().background(colors.errorContainer, CardShape).padding(if (compact) 10.dp else 18.dp),
        verticalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 12.dp),
    ) {
        ConflictTitle(compact = compact)
        Text(
            stringResource(R.string.conflict_hint, stringResource(R.string.app_name)),
            if (compact) Modifier.weight(1f, fill = false) else Modifier,
            color = colors.onErrorContainer, style = if (compact) Small else Body, overflow = TextOverflow.Ellipsis,
        )
        Action(stringResource(R.string.disable_module), disable, color = colors.error, onColor = colors.onError, enabled = enabled)
    }
}
