package app.zapert.ui

import android.os.Build
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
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

private val Night = darkColorScheme(
    // Graphite: near-monochrome, one soft periwinkle accent for "on" (in the spirit of Material You
    // on a neutral wallpaper). No neon gradients.
    background = Color(0xFF121316), surface = Color(0xFF121316),
    surfaceContainer = Color(0xFF1D1E22), surfaceContainerHigh = Color(0xFF28292E),
    onBackground = Color(0xFFE5E5EA), onSurface = Color(0xFFE5E5EA),
    onSurfaceVariant = Color(0xFFABACB5), outline = Color(0xFF8B8C95), outlineVariant = Color(0xFF3A3B41),
    primary = Color(0xFFB8C2EC), onPrimary = Color(0xFF22294A),
    primaryContainer = Color(0xFF363C58), onPrimaryContainer = Color(0xFFDCE1FA),
    secondary = Color(0xFFC4C3D3), onSecondary = Color(0xFF2D2D3A),
    tertiary = Color(0xFFD5C1D6), onTertiary = Color(0xFF3A2B3C),
    error = Color(0xFFFFB4AB), onError = Color(0xFF690005),
    errorContainer = Color(0xFF4A2629), onErrorContainer = Color(0xFFFFDAD6),
    surfaceVariant = Color(0xFF34353B),
)

private val Day = lightColorScheme(
    background = Color(0xFFF6F6F8), surface = Color(0xFFF6F6F8),
    surfaceContainer = Color.White, surfaceContainerHigh = Color(0xFFECECF0),
    onBackground = Color(0xFF1B1B1F), onSurface = Color(0xFF1B1B1F),
    onSurfaceVariant = Color(0xFF5B5C65), outline = Color(0xFF787983), outlineVariant = Color(0xFFE1E1E7),
    primary = Color(0xFF4D5578), onPrimary = Color.White,
    primaryContainer = Color(0xFFDDE1F6), onPrimaryContainer = Color(0xFF2C3352),
    secondary = Color(0xFF5D5C6C), onSecondary = Color.White,
    tertiary = Color(0xFF6D5A6E), onTertiary = Color.White,
    error = Color(0xFFB3261E), onError = Color.White,
    errorContainer = Color(0xFFF9DEDC), onErrorContainer = Color(0xFF601410),
    surfaceVariant = Color(0xFFE4E4EA),
)

internal val colors: ColorScheme
    @Composable get() = MaterialTheme.colorScheme

internal val SheetShape = RoundedCornerShape(26.dp)
internal val KeyShape = RoundedCornerShape(16.dp)
internal val Gutter = 20.dp

internal val Display = TextStyle(fontSize = 32.sp, lineHeight = 40.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-1.1).sp)
internal val Title = TextStyle(fontSize = 27.sp, lineHeight = 32.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.7).sp)
internal val Heading = TextStyle(fontSize = 19.sp, lineHeight = 25.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.3).sp)
internal val Label = TextStyle(fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold)
internal val Body = TextStyle(fontSize = 15.sp, lineHeight = 21.sp)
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
    val scheme = remember(context, LocalConfiguration.current, dark, dynamic) {
        if (dynamic && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        } else if (dark) Night else Day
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
        CompositionLocalProvider(LocalContentColor provides scheme.onSurface) {
            ProvideTextStyle(Body, content)
        }
    }
}

@Composable
internal fun Modifier.panel(color: Color = colors.surfaceContainer) = clip(SheetShape).background(color)

@Composable
internal fun labelsFit(labels: List<String>, style: TextStyle, available: Dp): Boolean {
    val measurer = rememberTextMeasurer()
    val pixels = with(LocalDensity.current) { available.roundToPx() }
    return labels.all { measurer.measure(it, style, maxLines = 1, softWrap = false).size.width <= pixels }
}

@Composable
internal fun SectionLabel(text: String) {
    Text(text, style = Small.copy(fontWeight = FontWeight.Medium), color = colors.primary,
        modifier = Modifier.padding(start = 8.dp, bottom = 10.dp))
}

@Composable
internal fun IconKey(
    icon: Glyph,
    description: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    color: Color = colors.onSurface,
    background: Color = Color.Transparent,
) {
    Box(
        Modifier.size(48.dp).clip(CircleShape).background(background)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Symbol(icon, if (enabled) color else colors.outline)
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
        Modifier.fillMaxWidth().defaultMinSize(minHeight = 54.dp).clip(CircleShape)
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
            Modifier.widthIn(max = 480.dp).fillMaxWidth().panel()
                .verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(title, style = Heading)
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
