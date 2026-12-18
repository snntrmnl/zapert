package app.zapert.ui

import android.os.Build
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.core.view.WindowCompat
import app.zapert.Phase
import app.zapert.R
import app.zapert.core.ThemeMode

private val Ink = Color(0xFF141414)
private val Paper = Color(0xFFF2F2F2)
private val Night = darkColorScheme(
    background = Color(0xFF0A0A0A), onBackground = Paper,
    surface = Ink, onSurface = Paper, surfaceTint = Color.Transparent,
    surfaceContainer = Color(0xFF1F1F1F), surfaceContainerHigh = Color(0xFF2A2A2A),
    surfaceVariant = Color(0xFF3C3C3C), onSurfaceVariant = Color(0xFF9A9A9A),
    outline = Color(0xFF888888), outlineVariant = Color(0xFF3C3C3C),
    primary = Color.White, onPrimary = Color.Black,
    primaryContainer = Color(0xFF2E2E2E), onPrimaryContainer = Color.White,
    secondary = Paper, onSecondary = Ink, tertiary = Paper, onTertiary = Ink,
    error = Color.White, onError = Color.Black,
    errorContainer = Color(0xFF2A2A2A), onErrorContainer = Paper,
)

private val Day = lightColorScheme(
    background = Color(0xFFF4F4F4), onBackground = Ink,
    surface = Color.White, onSurface = Ink, surfaceTint = Color.Transparent,
    surfaceContainer = Color(0xFFEFEFEF), surfaceContainerHigh = Color(0xFFE6E6E6),
    surfaceVariant = Color(0xFFC9C9C9), onSurfaceVariant = Color(0xFF585858),
    outline = Color(0xFF707070), outlineVariant = Color(0xFFCCCCCC),
    primary = Ink, onPrimary = Color.White,
    primaryContainer = Color(0xFFE2E2E2), onPrimaryContainer = Ink,
    secondary = Ink, onSecondary = Color.White, tertiary = Ink, onTertiary = Color.White,
    error = Ink, onError = Color.White,
    errorContainer = Color(0xFFE6E6E6), onErrorContainer = Ink,
)

internal val colors: ColorScheme
    @Composable get() = MaterialTheme.colorScheme

internal data class Accent(val color: Color, val onColor: Color)
private val DefaultAccent = Accent(Color(0xFF4C8DFF), Color.White)
internal val LocalAccent = staticCompositionLocalOf { DefaultAccent }

internal val SheetShape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp)
internal val CardShape = RoundedCornerShape(24.dp)
private val ActionShape = RoundedCornerShape(28.dp)
internal val Gutter = 20.dp

internal val Display = TextStyle(fontSize = 32.sp, lineHeight = 40.sp, fontWeight = FontWeight.Light, letterSpacing = (-0.6).sp)
internal val Title = TextStyle(fontSize = 28.sp, lineHeight = 35.sp, fontWeight = FontWeight.Normal, letterSpacing = (-0.5).sp)
internal val Heading = TextStyle(fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.Normal)
internal val Label = TextStyle(fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.Normal)
internal val Body = TextStyle(fontSize = 16.sp, lineHeight = 22.sp)
internal val Small = TextStyle(fontSize = 14.sp, lineHeight = 20.sp)
internal val Mono = TextStyle(fontSize = 13.sp, lineHeight = 19.sp, fontFamily = FontFamily.Monospace)

@Composable
internal fun OpusTheme(mode: ThemeMode, dynamic: Boolean, content: @Composable () -> Unit) {
    val dark = when (mode) {
        ThemeMode.System -> isSystemInDarkTheme()
        ThemeMode.Dark -> true
        ThemeMode.Light -> false
    }
    val context = LocalContext.current
    val (scheme, accent) = remember(context, LocalConfiguration.current, dark, dynamic) {
        if (dynamic && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val palette = if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            palette to Accent(palette.primary, palette.onPrimary)
        } else {
            (if (dark) Night else Day) to DefaultAccent
        }
    }
    val window = LocalActivity.current?.window
    val view = LocalView.current
    SideEffect {
        if (window != null) {
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
    }
    MaterialTheme(colorScheme = scheme) {
        CompositionLocalProvider(
            LocalContentColor provides scheme.onSurface,
            LocalAccent provides accent,
        ) {
            ProvideTextStyle(Body, content)
        }
    }
}

@Composable
internal fun Modifier.panel(color: Color = colors.surfaceContainer) = clip(CardShape).background(color)

@Composable
internal fun CardGroup(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxWidth().clip(CardShape),
        verticalArrangement = Arrangement.spacedBy(2.dp),
        content = content,
    )
}

@Composable
internal fun Modifier.groupRow() = fillMaxWidth().background(colors.surfaceContainer)

@Composable
internal fun labelsFit(labels: List<String>, style: TextStyle, available: Dp): Boolean {
    val measurer = rememberTextMeasurer()
    val pixels = with(LocalDensity.current) { available.roundToPx() }
    return labels.all { measurer.measure(it, style, maxLines = 1, softWrap = false).size.width <= pixels }
}

@Composable
internal fun SectionLabel(text: String) {
    Text(text, style = Small, color = colors.onSurfaceVariant,
        modifier = Modifier.padding(start = 8.dp, bottom = 10.dp))
}

@Composable
internal fun IconKey(
    icon: Glyph,
    description: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    color: Color = colors.primary,
    background: Color = colors.surfaceContainerHigh,
) {
    Box(
        Modifier.size(56.dp).clip(CircleShape).background(background)
            .border(1.dp, colors.outlineVariant, CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Symbol(icon, if (enabled) color else colors.outline, 25.dp)
    }
}

@Composable
internal fun Action(
    text: String,
    onClick: () -> Unit,
    icon: Glyph? = null,
    color: Color = colors.primary,
    onColor: Color = colors.onPrimary,
    enabled: Boolean = true,
) {
    Row(
        Modifier.fillMaxWidth().defaultMinSize(minHeight = 56.dp).clip(ActionShape)
            .background(if (enabled) color else colors.surfaceContainerHigh)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 13.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val foreground = if (enabled) onColor else colors.onSurfaceVariant
        if (icon != null) Symbol(icon, foreground, 21.dp)
        Text(text, style = Label, color = foreground, textAlign = TextAlign.Center)
    }
}

@Composable
internal fun Badge(color: Color, content: @Composable BoxScope.() -> Unit) {
    Box(
        Modifier.size(44.dp).background(color.copy(alpha = .10f), CircleShape),
        contentAlignment = Alignment.Center,
        content = content,
    )
}

@Composable
internal fun OpusDialog(title: String, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.widthIn(max = 480.dp).fillMaxWidth().panel(colors.surface)
                .border(1.dp, colors.outlineVariant, CardShape)
                .verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(title, style = Title)
            content()
        }
    }
}

@Composable
internal fun AccessNotice(phase: Phase, reason: String, home: () -> Unit) {
    Column(Modifier.fillMaxWidth().panel().padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        EmptyView(Glyph.Lock, stringResource(if (phase == Phase.NoRoot) R.string.root_required else R.string.checking_root), reason)
        Action(stringResource(R.string.go_home), home, Glyph.Home)
    }
}

@Composable
internal fun EmptyView(icon: Glyph, title: String, hint: String) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = Gutter, vertical = 38.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Badge(colors.tertiary) { Symbol(icon, colors.tertiary, 24.dp) }
        Spacer(Modifier.height(18.dp))
        Text(title, style = Heading, textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Text(hint, color = colors.onSurfaceVariant, textAlign = TextAlign.Center)
    }
}
