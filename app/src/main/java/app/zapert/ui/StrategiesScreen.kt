package app.zapert.ui

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.zapert.R
import app.zapert.UiState
import app.zapert.core.Strategy

private enum class Family(@StringRes val title: Int?) {
    General(R.string.general_family),
    FakeTls(R.string.tls_family),
    SimpleFake(R.string.simple_family),
    Experimental(null),
}

@Composable
internal fun StrategiesScreen(state: UiState, choose: (String) -> Unit, toggleWorking: (String) -> Unit, vm: app.zapert.MainViewModel) {
    state.pick?.let { PickDialog(it, state, vm) }
    val groups = remember(state.strategies) {
        state.strategies.groupBy {
            when {
                it.id.startsWith("fake_tls_auto") -> Family.FakeTls
                it.id.startsWith("simple_fake") -> Family.SimpleFake
                it.id == "exp" -> Family.Experimental
                else -> Family.General
            }
        }.toSortedMap()
    }
    val working = state.strategies.filter { it.id in state.workingStrategyIds }
    val current = if (state.showRunningStrategy) state.runningStrategyId else state.selectedStrategyId
    val rows: @Composable (List<Strategy>) -> Unit = { variants ->
        Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            variants.forEach { variant ->
                StrategyRow(
                    variant, selected = variant.id == current, working = variant.id in state.workingStrategyIds,
                    enabled = state.acceptsPreferences, choose = choose, toggleWorking = toggleWorking,
                )
            }
        }
    }

    LazyColumn(
        Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = Gutter, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item("current") { CurrentStrategy(state, current, toggleWorking) }
        item("pick") {
            Action(stringResource(R.string.pick_strategy), vm::pickStrategy, icon = Glyph.Pulse, enabled = state.acceptsCommands)
        }
        if (state.isOn || working.isEmpty()) {
            item("hint") {
                Column(Modifier.padding(horizontal = 8.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (state.isOn) Text(stringResource(R.string.restart_strategy), color = colors.onSurfaceVariant)
                    if (working.isEmpty()) Text(stringResource(R.string.working_hint), color = colors.onSurfaceVariant)
                }
            }
        }
        if (working.isNotEmpty()) {
            item("working") {
                Box(Modifier.padding(top = 8.dp)) { SectionLabel(stringResource(R.string.working_strategies)) }
                CardGroup { rows(working) }
            }
        }
        item("families") {
            Box(Modifier.padding(top = 8.dp)) { SectionLabel(stringResource(R.string.all_strategies)) }
        }
        groups.forEach { (family, variants) ->
            item(family.name) {
                CardGroup {
                    val title = family.title
                    if (title == null) rows(variants)
                    else VariantGroup(title, variants.size) { rows(variants) }
                }
            }
        }
    }
}

@Composable
private fun CurrentStrategy(state: UiState, id: String?, toggleWorking: (String) -> Unit) {
    val name = state.displayStrategy()
    val tint = colors.onSurface
    Row(
        Modifier.fillMaxWidth().panel()
            .padding(start = 18.dp, end = 8.dp, top = 18.dp, bottom = 18.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Symbol(Glyph.Layers, tint, 26.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                stringResource(if (state.showRunningStrategy) R.string.active_strategy else R.string.selected_strategy),
                color = colors.onSurfaceVariant, style = Small,
            )
            Text(name, color = tint, style = Heading)
            state.NextStrategyHint()
        }
        if (id != null) {
            WorkingStar(name, id in state.workingStrategyIds, tint) { toggleWorking(id) }
        }
    }
}

@Composable
private fun VariantGroup(@StringRes title: Int, count: Int, content: @Composable () -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val rotation by animateFloatAsState(if (expanded) 180f else 0f, label = "family")
    Row(
        Modifier.groupRow().clickable(
            role = Role.Button,
            onClickLabel = stringResource(if (expanded) R.string.collapse else R.string.expand),
        ) { expanded = !expanded }.padding(horizontal = 18.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(stringResource(title), style = Label)
            Text(
                pluralStringResource(R.plurals.variant_count, count, count),
                color = colors.onSurfaceVariant, style = Small,
            )
        }
        Box(Modifier.rotate(rotation)) { Symbol(Glyph.Down, colors.onSurfaceVariant, 22.dp) }
    }
    AnimatedVisibility(
        visible = expanded,
        enter = expandVertically(expandFrom = Alignment.Top) + fadeIn(),
        exit = shrinkVertically(shrinkTowards = Alignment.Top) + fadeOut(),
    ) { content() }
}

@Composable
private fun StrategyRow(
    strategy: Strategy,
    selected: Boolean,
    working: Boolean,
    enabled: Boolean,
    choose: (String) -> Unit,
    toggleWorking: (String) -> Unit,
) {
    Row(
        Modifier.groupRow().padding(end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.weight(1f).heightIn(min = 60.dp)
                .selectable(selected, enabled = enabled, role = Role.RadioButton) { choose(strategy.id) }
                .padding(start = 18.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RadioButton(selected = selected, enabled = enabled, onClick = null)
            Text(strategy.name, style = Label, color = if (selected) colors.primary else colors.onSurface)
        }
        WorkingStar(strategy.name, working) { toggleWorking(strategy.id) }
    }
}

@Composable
private fun WorkingStar(
    name: String,
    marked: Boolean,
    tint: Color = if (marked) colors.primary else colors.outline,
    toggle: () -> Unit,
) {
    val label = stringResource(if (marked) R.string.unmark_working else R.string.mark_working, name)
    Box(
        Modifier.size(48.dp).clip(CircleShape)
            .toggleable(marked, role = Role.Checkbox) { toggle() }
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Symbol(Glyph.Star, tint, 22.dp, filled = marked)
    }
}
