package app.zapert.ui

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.zapert.MainViewModel
import app.zapert.Phase
import app.zapert.R
import app.zapert.UiState

private enum class Page(@StringRes val title: Int, val icon: Glyph? = null, @StringRes val tab: Int = title) {
    Home(R.string.home, Glyph.Home),
    Strategies(R.string.strategies, Glyph.Layers),
    Sites(R.string.sites, Glyph.Globe, R.string.sites_tab),
    Log(R.string.log, Glyph.Log),
    Settings(R.string.settings),
    About(R.string.about),
}

private val tabs = Page.entries.filter { it.icon != null }

internal val UiState.acceptsCommands: Boolean
    get() = !busy && (phase == Phase.Running || phase == Phase.Stopped)

// Preferences can still be edited on the device while waiting for a KernelSU grant.
internal val UiState.acceptsPreferences: Boolean
    get() = acceptsCommands || (!busy && phase == Phase.NoRoot)

@Composable
fun ZapretApp(vm: MainViewModel) {
    val state by vm.state.collectAsStateWithLifecycle()
    OpusTheme(state.theme, state.dynamicColorAvailable && state.dynamicColor) {
        var tab by rememberSaveable { mutableStateOf(Page.Home) }
        var detail by rememberSaveable { mutableStateOf<Page?>(null) }
        val screens = rememberSaveableStateHolder()
        val back = {
            when (detail) {
                Page.About -> detail = Page.Settings
                Page.Settings -> detail = null
                else -> tab = Page.Home
            }
        }
        BackHandler(enabled = detail != null || tab != Page.Home, onBack = back)

        Column(
            Modifier.fillMaxSize().background(colors.surface).safeDrawingPadding(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            AnimatedContent(
                targetState = detail ?: tab,
                modifier = Modifier.weight(1f).widthIn(max = 620.dp).fillMaxWidth(),
                transitionSpec = {
                    (fadeIn(tween(190)) + slideInHorizontally(tween(220)) { width ->
                        (if (targetState.ordinal > initialState.ordinal) 1 else -1) * width / 18
                    }) togetherWith fadeOut(tween(100))
                },
                label = "page",
            ) { page ->
                screens.SaveableStateProvider(page.name) {
                    Column(Modifier.fillMaxSize()) {
                        Header(page, back) { detail = Page.Settings }
                        val home = { tab = Page.Home }
                        when (page) {
                            Page.Home -> Dashboard(state, vm) { tab = Page.Strategies }
                            Page.Strategies -> StrategiesScreen(state, vm::selectStrategy, vm::toggleWorking, vm)
                            Page.Sites -> SitesScreen(state, vm, home)
                            Page.Log -> LogScreen(state, vm::refreshLog, home)
                            Page.Settings -> SettingsScreen(state, vm) { detail = Page.About }
                            Page.About -> AboutScreen()
                        }
                    }
                }
            }
            if (detail == null && WindowInsets.ime.getBottom(LocalDensity.current) == 0) {
                TabBar(tab) { tab = it }
            }
        }
        state.error?.let { failure ->
            FailureDialog(failure.ifBlank { state.log }, vm::clearError)
        }
    }
}

@Composable
private fun Header(page: Page, onBack: () -> Unit, onSettings: () -> Unit) {
    val subpage = page.icon == null
    Row(
        Modifier.fillMaxWidth().padding(start = if (subpage) 14.dp else Gutter, end = 16.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (subpage) {
            IconKey(Glyph.Back, stringResource(R.string.back), onBack)
            Spacer(Modifier.width(14.dp))
        }
        if (page == Page.Home) {
            Mark(32.dp)
            Spacer(Modifier.width(9.dp))
            Text(
                stringResource(R.string.app_name), modifier = Modifier.weight(1f),
                style = Title.copy(fontSize = 23.sp, letterSpacing = (-0.9).sp),
            )
        } else {
            Text(stringResource(page.title), Modifier.weight(1f).semantics { heading() }, style = Title)
        }
        if (!subpage) IconKey(Glyph.Gear, stringResource(Page.Settings.title), onSettings, background = colors.surfaceContainer)
    }
}

@Composable
private fun TabBar(current: Page, onSelect: (Page) -> Unit) {
    BoxWithConstraints(Modifier.widthIn(max = 620.dp).fillMaxWidth()) {
        val style = Small.copy(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium)
        val names = tabs.map { stringResource(it.tab) }
        val showLabels = labelsFit(names, style, maxWidth / tabs.size - 8.dp)
        Row(Modifier.fillMaxWidth().selectableGroup()) {
            tabs.forEachIndexed { index, page ->
                val selected = current == page
                val name = names[index]
                val tint by animateColorAsState(
                    if (selected) colors.primaryContainer else Color.Transparent, tween(180), label = "tab",
                )
                Column(
                    Modifier.weight(1f).selectable(selected, role = Role.Tab) { onSelect(page) }
                        .semantics { if (!showLabels) contentDescription = name }
                        .padding(vertical = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Box(
                        Modifier.size(64.dp, 34.dp).background(tint, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Symbol(requireNotNull(page.icon), if (selected) colors.onPrimaryContainer else colors.onSurfaceVariant)
                    }
                    if (showLabels) {
                        Text(
                            name, style = style, textAlign = TextAlign.Center, maxLines = 1, softWrap = false,
                            color = if (selected) colors.primary else colors.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}
