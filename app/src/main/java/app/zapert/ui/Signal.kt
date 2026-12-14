package app.zapert.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import app.zapert.Phase
import app.zapert.R
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private enum class SignalTone { Idle, Live, Locked }

private data class SignalPalette(val key: Color, val onKey: Color, val crest: Color, val shadow: Color)

@Composable
private fun SignalTone.palette(): SignalPalette {
    val scheme = colors
    val dark = scheme.surface.luminance() < .5f
    // Keep fine strokes brighter than the solid key, even with subdued wallpaper colors.
    val highlight = if (dark) .08f else .27f
    val depth = if (dark) .12f else .04f
    val (key, onKey, accent) = when (this) {
        SignalTone.Idle -> Triple(scheme.tertiary, scheme.onTertiary, scheme.secondary)
        SignalTone.Live -> Triple(scheme.primary, scheme.onPrimary, scheme.secondary)
        SignalTone.Locked -> Triple(scheme.secondary, scheme.onSecondary, scheme.tertiary)
    }
    val crest = if (this == SignalTone.Locked) scheme.primary else key
    return SignalPalette(key, onKey, lerp(crest, Color.White, highlight), lerp(accent, Color.Black, depth))
}

@Composable
internal fun Signal(
    diameter: Dp,
    phase: Phase,
    status: String,
    enabled: Boolean,
    onToggle: () -> Unit,
) {
    val waiting = phase == Phase.Checking || phase == Phase.Starting || phase == Phase.Stopping
    val tone = when (phase) {
        Phase.Running, Phase.Starting -> SignalTone.Live
        Phase.Checking, Phase.NoRoot -> SignalTone.Locked
        else -> SignalTone.Idle
    }
    val interaction = remember { MutableInteractionSource() }
    val haptics = LocalHapticFeedback.current
    val down by interaction.collectIsPressedAsState()
    val scale = animateFloatAsState(if (down) .94f else 1f, tween(if (down) 90 else 240), label = "press")
    val turn = remember { Animatable(0f) }
    LaunchedEffect(waiting) {
        if (waiting) {
            turn.animateTo(turn.value + 360f, infiniteRepeatable(tween(4200, easing = LinearEasing)))
        }
    }
    val description = stringResource(R.string.bypass)
    val control = if (phase == Phase.NoRoot || phase == Phase.Checking) Modifier else {
        Modifier.toggleable(
            value = phase == Phase.Running, enabled = enabled, role = Role.Switch,
            interactionSource = interaction, indication = null,
            onValueChange = { on ->
                haptics.performHapticFeedback(if (on) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)
                onToggle()
            },
        ).semantics {
            contentDescription = description
            stateDescription = status
        }
    }
    Box(
        Modifier.size(diameter).then(control).graphicsLayer {
            scaleX = scale.value
            scaleY = scale.value
        },
        contentAlignment = Alignment.Center,
    ) {
        Crossfade(tone, animationSpec = tween(480), label = "signal") { mode ->
            val palette = mode.palette()
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Coil(palette, mode == SignalTone.Live, turn.asState())
                Box(
                    Modifier.size(diameter * .398f)
                        .background(palette.key.copy(alpha = .065f), CircleShape)
                        .border(diameter * .003f, palette.key.copy(alpha = .25f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier.size(diameter * .35f).background(
                            Brush.verticalGradient(listOf(lerp(palette.key, palette.crest, .38f), palette.key)),
                            CircleShape,
                        ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Symbol(
                            if (mode == SignalTone.Locked) Glyph.Lock else Glyph.Power,
                            palette.onKey, diameter * .163f,
                        )
                    }
                }
            }
        }
    }
}

private data class Loop(val center: Offset, val tilt: Float, val radii: Size, val color: Color)

// Each cross section of the torus twists a little further around the power key.
// The display list stays still until a phase change. Only the layer rotates while waiting.
@Composable
private fun Coil(tone: SignalPalette, live: Boolean, turn: State<Float>) {
    Box(
        Modifier.fillMaxSize().graphicsLayer { rotationZ = turn.value }
            .drawWithCache {
                val factor = size.minDimension / 320f
                val glow = Brush.radialGradient(
                    0f to tone.key.copy(alpha = .15f),
                    .62f to tone.shadow.copy(alpha = .10f),
                    1f to Color.Transparent,
                    radius = size.minDimension * .5f,
                )
                val count = 96
                val loops = List(count) { i ->
                    val t = (2 * PI * i / count).toFloat()
                    val wave = 3 * t + if (live) 1.4f else .15f
                    val distance = 106f + 6f * sin(wave)
                    val point = Offset(distance * cos(t), distance * sin(t))
                    val radii = Size(26f + 6f * sin(wave + .4f), 52f + 11f * cos(wave - .7f))
                    val tilt = i * 360f / count + 22f + 13f * cos(wave)
                    val color = lerp(tone.shadow, tone.crest, .5f + .5f * cos(2 * t + .8f))
                    Loop(point, tilt, radii, color.copy(alpha = .82f))
                }
                val stroke = Stroke(width = 1.08f)
                onDrawBehind {
                    drawCircle(glow)
                    scale(factor, pivot = center) {
                        loops.forEach { loop ->
                            val point = center + loop.center
                            rotate(loop.tilt, pivot = point) {
                                drawOval(
                                    loop.color, point - Offset(loop.radii.width, loop.radii.height),
                                    loop.radii * 2f, style = stroke,
                                )
                            }
                        }
                    }
                }
            },
    )
}
