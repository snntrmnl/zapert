package app.zapert.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import app.zapert.Phase
import app.zapert.R
import app.zapert.UiState

@Composable
internal fun PowerButton(state: UiState, status: String, compact: Boolean, onToggle: () -> Unit) {
    val waiting = state.phase == Phase.Checking || state.phase == Phase.Starting || state.phase == Phase.Stopping
    val locked = state.phase == Phase.NoRoot
    val interaction = remember { MutableInteractionSource() }
    val haptics = LocalHapticFeedback.current
    val down by interaction.collectIsPressedAsState()
    val scale = animateFloatAsState(if (down) .94f else 1f, tween(if (down) 90 else 240), label = "press")
    val description = stringResource(R.string.bypass)
    Box(
        Modifier.size(if (compact) 64.dp else 120.dp)
            .toggleable(
                value = state.isOn, enabled = state.acceptsCommands, role = Role.Switch,
                interactionSource = interaction, indication = null,
                onValueChange = { on ->
                    haptics.performHapticFeedback(if (on) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)
                    onToggle()
                },
            )
            .semantics {
                contentDescription = description
                stateDescription = status
            }
            .graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
                alpha = if (waiting) .5f else 1f
            }
            .background(if (state.isOn) colors.primary else colors.surfaceContainerHigh, CircleShape)
            .border(1.dp, if (state.isOn) colors.primary else colors.outlineVariant, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        val iconSize = if (compact) 30.dp else 48.dp
        when {
            locked -> Symbol(Glyph.Lock, colors.onSurfaceVariant, if (compact) iconSize else 46.dp)
            state.isOn -> Symbol(Glyph.Power, colors.onPrimary, iconSize)
            else -> Symbol(Glyph.Power, colors.primary, iconSize)
        }
        if (waiting) {
            CircularProgressIndicator(
                modifier = Modifier.matchParentSize().clearAndSetSemantics {},
                color = colors.primary, strokeWidth = 2.dp, trackColor = Color.Transparent,
            )
        }
    }
}
