package app.zapert.ui

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.zapert.MainViewModel
import app.zapert.Phase
import app.zapert.R
import app.zapert.UiState
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.roundToInt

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

        val pageWidth = Modifier.widthIn(max = 620.dp).fillMaxWidth()
        Column(
            Modifier.fillMaxSize().background(colors.background)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top)),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val barHeight = if (LocalConfiguration.current.screenHeightDp < 480) 58.dp else 70.dp
            val keyboard = WindowInsets.ime.getBottom(LocalDensity.current) > 0
            Box(pageWidth.weight(1f).background(colors.surface)) {
                AnimatedContent(
                    targetState = detail ?: tab,
                    modifier = Modifier.fillMaxSize(),
                    transitionSpec = {
                        if (initialState in tabs && targetState in tabs) {
                            fadeIn(tween(160)) togetherWith fadeOut(tween(100))
                        } else {
                            (fadeIn(tween(190)) + slideInHorizontally(tween(220)) { width ->
                                (if (targetState.ordinal > initialState.ordinal) 1 else -1) * width / 18
                            }) togetherWith fadeOut(tween(100))
                        }
                    },
                    label = "page",
                ) { page ->
                    screens.SaveableStateProvider(page.name) {
                        // Keep the outgoing tab at its original height while Settings opens.
                        val bottom = if (page in tabs && !keyboard) barHeight else 0.dp
                        Column(Modifier.fillMaxSize().padding(bottom = bottom).background(colors.background)) {
                            Header(page, back) { detail = it }
                            Column(Modifier.fillMaxSize().clip(SheetShape).background(colors.surface)) {
                                val home = { tab = Page.Home }
                                when (page) {
                                    Page.Home -> Dashboard(state, vm) { tab = Page.Strategies }
                                    Page.Strategies -> StrategiesScreen(state, vm::selectStrategy, vm::toggleWorking, vm)
                                    Page.Sites -> SitesScreen(state, vm, home)
                                    Page.Log -> LogScreen(state, vm::refreshLog, home)
                                    Page.Settings -> SettingsScreen(state, vm)
                                    Page.About -> AboutScreen()
                                }
                            }
                        }
                    }
                }
                if (detail == null && !keyboard) {
                    TabBar(tab, barHeight, Modifier.align(Alignment.BottomCenter)) { tab = it }
                }
            }
            Spacer(pageWidth.background(colors.surface).windowInsetsBottomHeight(WindowInsets.safeDrawing))
        }
        state.error?.let { failure ->
            FailureDialog(failure.ifBlank { state.log }, vm::clearError)
        }
    }
}

@Composable
private fun Header(page: Page, onBack: () -> Unit, open: (Page) -> Unit) {
    val subpage = page.icon == null
    Row(
        Modifier.fillMaxWidth().padding(
            horizontal = Gutter, vertical = if (LocalConfiguration.current.screenHeightDp < 480) 4.dp else 12.dp,
        ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (subpage) {
            IconKey(Glyph.Back, stringResource(R.string.back), onBack)
            Spacer(Modifier.width(14.dp))
        }
        if (page == Page.Home) {
            Mark(32.dp)
            Spacer(Modifier.width(10.dp))
        }
        Text(
            stringResource(if (page == Page.Home) R.string.app_name else page.title),
            Modifier.weight(1f).semantics { heading() }, style = Display, color = colors.onBackground,
        )
        when (page) {
            Page.Settings -> IconKey(Glyph.Info, stringResource(Page.About.title), { open(Page.About) })
            Page.About -> Unit
            else -> IconKey(Glyph.Gear, stringResource(Page.Settings.title), { open(Page.Settings) })
        }
    }
}

// Positions are in tab units, with zero at the centre of the first icon.
private class TabPress(initial: Int) {
    var held by mutableStateOf(true)
    var position by mutableStateOf(initial.toFloat())
    var preview by mutableStateOf(false)
    val index get() = position.roundToInt()

    fun moveTo(x: Float) {
        // Pull toward the nearest icon without snapping at the midpoint.
        val offset = x - x.roundToInt()
        position = x - offset * .8f * (1f - 2f * abs(offset))
    }
}

private const val TabSpan = .8f
private const val TabMargin = (1f - TabSpan) / 2f

private fun Modifier.tabGestures(
    direction: LayoutDirection,
    onPress: (TabPress) -> Unit,
    select: (Page) -> Unit,
) = pointerInput(direction) {
    // Intercept touch here. The children keep keyboard and accessibility actions.
    awaitEachGesture {
        val first = awaitFirstDown(pass = PointerEventPass.Initial)
        first.consume()
        fun positionAt(x: Float): Float {
            val start = if (direction == LayoutDirection.Ltr) x else size.width - x
            val fraction = (start / size.width - TabMargin) / TabSpan
            return (fraction * tabs.size - .5f).coerceIn(0f, tabs.lastIndex.toFloat())
        }
        val active = TabPress(positionAt(first.position.x).roundToInt())
        onPress(active)
        try {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val change = event.changes.singleOrNull() ?: break
                if (change.id != first.id || change.isConsumed) break
                change.consume()
                val point = change.position
                val slop = viewConfiguration.touchSlop
                if (point.y !in -slop..(size.height + slop) || point.x !in -slop..(size.width + slop)) break
                if (abs(point.x - first.position.x) > slop) active.preview = true
                if (active.preview) active.moveTo(positionAt(point.x))
                if (!change.pressed) {
                    select(tabs[active.index])
                    break
                }
            }
        } finally {
            active.held = false
        }
    }
}

@Composable
private fun TabBar(current: Page, height: Dp, modifier: Modifier, onSelect: (Page) -> Unit) {
    val select by rememberUpdatedState(onSelect)
    val direction = LocalLayoutDirection.current
    var press by remember { mutableStateOf<TabPress?>(null) }
    val gesture = press
    val touch = gesture?.takeIf { it.held }
    LaunchedEffect(touch) {
        if (touch != null) {
            delay(350)
            touch.preview = true
        }
    }

    val selected = tabs.indexOf(current)
    val preview = touch?.preview == true
    val focused = touch?.index ?: selected
    val down by animateFloatAsState(if (touch != null) 1f else 0f, tween(110), label = "press")
    val reveal by animateFloatAsState(
        if (preview) 1f else 0f, tween(180, easing = LinearOutSlowInEasing), label = "hint",
    )
    // Each press starts under the finger. The two springs stretch the capsule
    // on quick reversals and settle on the last icon as the preview fades.
    val position = touch?.position ?: gesture?.index?.toFloat() ?: selected.toFloat()
    val fast = key(gesture) {
        animateFloatAsState(position, spring(.82f, 2600f, .001f), label = "leading")
    }
    val slow = key(gesture) {
        animateFloatAsState(position, spring(.86f, 1000f, .001f), label = "trailing")
    }
    val fill = colors.primaryContainer
    val restingFill = lerp(fill, colors.onPrimaryContainer, .04f)
    val outline = colors.outline
    val surface = colors.surface
    val inactive = lerp(colors.onSurfaceVariant, colors.onSurface, .45f)
    val top = if (height > 58.dp) 3.dp else 0.dp
    Box(
        modifier.fillMaxWidth().height(height).background(surface)
            .tabGestures(direction, onPress = { press = it }, select = { select(it) })
            .padding(top = top)
            .drawBehind {
                if (reveal > 0f) {
                    val depth = 136.dp.toPx()
                    drawRect(
                        Brush.verticalGradient(
                            0f to surface.copy(alpha = 0f), .55f to surface.copy(alpha = .92f), 1f to surface,
                            startY = -depth, endY = 0f,
                        ),
                        Offset(0f, -depth), Size(size.width, depth), alpha = reveal,
                    )
                }
            },
        contentAlignment = Alignment.TopCenter,
    ) {
        Row(
            Modifier.fillMaxWidth(TabSpan).height(50.dp).selectableGroup()
                .drawBehind {
                    val slot = size.width / tabs.size
                    val width = minOf(68.dp.toPx(), slot * .84f)
                    val h = width * .74f
                    val stroke = 1.dp.toPx()
                    fun center(index: Float): Float {
                        val x = (index + .5f) * slot
                        return if (layoutDirection == LayoutDirection.Ltr) x else size.width - x
                    }
                    val distance = abs(fast.value - selected).coerceAtMost(1f)
                    val anchor = 1f - down * (1f - distance)
                    val origin = Offset(center(selected.toFloat()) - width / 2, (size.height - h) / 2)
                    val bounds = Size(width, h)
                    val radius = CornerRadius(h / 2)
                    drawRoundRect(restingFill, origin, bounds, radius, alpha = anchor)
                    drawRoundRect(outline, origin, bounds, radius, alpha = anchor, style = Stroke(stroke))
                    if (down > 0f) {
                        val stretch = minOf(abs(fast.value - slow.value) * slot, width * .32f)
                        val w = width * (.88f + reveal * .22f) + stretch
                        val movingHeight = h * (.86f + reveal * .19f - .4f * stretch / width)
                        drawRoundRect(
                            fill, Offset(center((fast.value + slow.value) / 2) - w / 2, (size.height - movingHeight) / 2),
                            Size(w, movingHeight), CornerRadius(movingHeight / 2), alpha = down,
                        )
                    }
                },
        ) {
            tabs.forEachIndexed { index, page ->
                val name = stringResource(page.tab)
                val emphasis by animateFloatAsState(
                    if (index == focused) 1f else if (index == selected) .3f else 0f,
                    tween(140), label = "icon",
                )
                Box(
                    Modifier.weight(1f).height(50.dp)
                        .selectable(
                            selected = current == page, interactionSource = null, indication = null,
                            role = Role.Tab, onClick = { select(page) },
                        )
                        .semantics { contentDescription = name },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(Modifier.graphicsLayer {
                        val lift = reveal * emphasis
                        translationY = -3.dp.toPx() * lift
                        scaleX = 1f + .1f * lift
                        scaleY = scaleX
                    }) {
                        Symbol(requireNotNull(page.icon), lerp(inactive, colors.onPrimaryContainer, emphasis), 25.dp)
                    }
                }
            }
        }
        if (preview || reveal > 0f) {
            TabHint(gesture?.index ?: focused, reveal)
        }
    }
}

@Composable
private fun TabHint(index: Int, reveal: Float) {
    val center by animateFloatAsState(index.toFloat(), spring(.9f, 620f, .001f), label = "hint position")
    Text(
        stringResource(tabs[index].tab),
        Modifier.clearAndSetSemantics {}
            .layout { measurable, constraints ->
                val margin = 8.dp.roundToPx()
                val width = constraints.maxWidth
                val label = measurable.measure(constraints.copy(maxWidth = (width - 2 * margin).coerceAtLeast(0)))
                layout(width, 0) {
                    val x = width * (TabMargin + TabSpan * (center + .5f) / tabs.size) - label.width / 2f
                    val left = x.roundToInt().coerceIn(margin, (width - label.width - margin).coerceAtLeast(margin))
                    label.placeRelative(left, -label.height - 10.dp.roundToPx())
                }
            }
            .graphicsLayer {
                alpha = reveal
                scaleX = .72f + .28f * reveal
                scaleY = scaleX
                translationY = 12.dp.toPx() * (1f - reveal)
            }
            .background(Color.White, CircleShape)
            .border(1.dp, Color.Black.copy(alpha = .1f), CircleShape)
            .animateContentSize(spring(.9f, 700f), Alignment.Center)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        color = Color.Black, style = Small, maxLines = 1, overflow = TextOverflow.Ellipsis,
    )
}
