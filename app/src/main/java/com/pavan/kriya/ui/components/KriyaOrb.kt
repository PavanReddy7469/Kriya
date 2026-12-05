package com.pavan.kriya.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.pavan.kriya.ui.theme.KriyaColors
import kotlin.math.sin

enum class OrbState {
    IDLE,
    LISTENING,
    THINKING,
    SUCCESS,
    ERROR,
    PAUSED
}

/**
 * 60fps Canvas-drawn KriyaOrb (max 2 animated layers, zero image assets).
 * Pauses animations when [isActive] is false or [reduceAnimations] is true.
 */
@Composable
fun KriyaOrb(
    state: OrbState,
    modifier: Modifier = Modifier,
    size: Dp = 136.dp,
    amplitude: Float = 0.5f,
    isActive: Boolean = true,
    reduceAnimations: Boolean = false
) {
    val haptic = LocalHapticFeedback.current
    LaunchedEffect(state) {
        if (state == OrbState.SUCCESS || state == OrbState.ERROR) {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        }
    }

    val shouldAnimate = isActive && !reduceAnimations && state != OrbState.PAUSED
    val infinite = rememberInfiniteTransition(label = "kriya_orb")
    val phase by if (shouldAnimate) {
        infinite.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(
                    durationMillis = when (state) {
                        OrbState.THINKING -> 1400
                        OrbState.LISTENING -> 900
                        OrbState.ERROR -> 450
                        else -> 2800
                    },
                    easing = LinearEasing
                ),
                repeatMode = RepeatMode.Restart
            ),
            label = "orb_phase"
        )
    } else {
        androidx.compose.runtime.remember { androidx.compose.runtime.mutableFloatStateOf(0.25f) }
    }

    val stateDesc = "Kriya orb: ${state.name.lowercase()}"
    Canvas(
        modifier = modifier
            .size(size)
            .semantics { contentDescription = stateDesc }
    ) {
        val radius = this.size.minDimension / 2f
        val cx = this.size.width / 2f
        val cy = this.size.height / 2f
        val shakeOffset = if (state == OrbState.ERROR && shouldAnimate) {
            (sin(phase * Math.PI * 6) * 6f).toFloat()
        } else 0f

        val center = Offset(cx + shakeOffset, cy)

        val coreColors = when (state) {
            OrbState.IDLE, OrbState.LISTENING, OrbState.THINKING ->
                listOf(KriyaColors.Indigo, KriyaColors.Violet, KriyaColors.Cyan)
            OrbState.SUCCESS ->
                listOf(KriyaColors.Green, KriyaColors.Cyan)
            OrbState.ERROR ->
                listOf(KriyaColors.Amber, Color(0xFFD97706))
            OrbState.PAUSED ->
                listOf(Color(0xFF475569), Color(0xFF334155))
        }

        val pulseFactor = when (state) {
            OrbState.LISTENING -> 1f + (0.08f + amplitude.coerceIn(0f, 1f) * 0.14f) * sin(phase * Math.PI * 2).toFloat()
            OrbState.SUCCESS -> 1f + 0.14f * phase
            OrbState.IDLE -> 1f + 0.05f * sin(phase * Math.PI * 2).toFloat()
            else -> 1f
        }

        // Layer 1: Soft outer glow / ripple
        val glowAlpha = when (state) {
            OrbState.PAUSED -> 0.14f
            OrbState.SUCCESS -> (0.45f * (1f - phase)).coerceAtLeast(0.15f)
            else -> 0.35f
        }
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(coreColors.last().copy(alpha = glowAlpha), Color.Transparent),
                center = center,
                radius = radius * 1.0f * pulseFactor
            ),
            radius = radius * pulseFactor,
            center = center
        )

        // Layer 2: Core gradient sphere (rotating swirl when THINKING)
        val coreRadius = radius * 0.68f * (if (state == OrbState.LISTENING) pulseFactor else 1f)
        val rotationDeg = if (state == OrbState.THINKING && shouldAnimate) phase * 360f else 0f
        rotate(degrees = rotationDeg, pivot = center) {
            drawCircle(
                brush = Brush.sweepGradient(
                    colors = coreColors + coreColors.first(),
                    center = center
                ),
                radius = coreRadius,
                center = center
            )
        }
    }
}
