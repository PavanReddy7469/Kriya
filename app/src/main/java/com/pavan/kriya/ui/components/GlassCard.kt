package com.pavan.kriya.ui.components

import android.util.Log
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.pavan.kriya.ui.theme.KriyaColors
import com.pavan.kriya.ui.theme.KriyaDimens
import kotlinx.coroutines.delay

/**
 * Reusable surface card with 1dp outline (no bare border on pure black).
 */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = KriyaDimens.CardRadius,
    padding: Dp = KriyaDimens.CardPadding,
    surfaceColor: Color = MaterialTheme.colorScheme.surface,
    reduceAnimations: Boolean = false,
    onClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit
) {
    val shape = RoundedCornerShape(cornerRadius)
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (onClick != null && pressed && !reduceAnimations) 0.98f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "glass_press"
    )

    val baseModifier = modifier
        .scale(scale)
        .clip(shape)
        .background(surfaceColor, shape)
        .border(BorderStroke(1.dp, MaterialTheme.colorScheme.outline), shape)
        .let { m ->
            if (onClick != null) {
                m.clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
            } else {
                m
            }
        }

    Box(
        modifier = baseModifier.padding(padding),
        content = content
    )
}

/**
 * Single-line label for buttons and chips that never wraps across lines
 * and logs overflow in debug builds.
 */
@Composable
fun SingleLineLabel(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    style: TextStyle = LocalTextStyle.current
) {
    Text(
        text = text,
        modifier = modifier,
        color = color,
        style = style,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Ellipsis,
        onTextLayout = { result ->
            if (result.hasVisualOverflow || result.lineCount > 1) {
                Log.w("KriyaUI", "SingleLineLabel overflow/wrap: \"$text\" (lines=${result.lineCount})")
            }
        }
    )
}

@Composable
fun ConfettiBurst(
    visible: Boolean,
    reduceAnimations: Boolean = false,
    onFinished: () -> Unit
) {
    if (!visible) return
    val progress by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessLow),
        label = "confetti"
    )
    LaunchedEffect(visible) {
        delay(1400L)
        onFinished()
    }
    if (reduceAnimations) return
    val colors = remember {
        listOf(KriyaColors.Indigo, KriyaColors.Violet, KriyaColors.Cyan, KriyaColors.Green, KriyaColors.Amber)
    }
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(140.dp)
    ) {
        val cx = size.width / 2f
        val cy = size.height / 2f
        for (i in 0 until 24) {
            val angle = (i * 15f) * (Math.PI / 180.0)
            val dist = (30f + (i % 4) * 28f) * progress
            val x = cx + (Math.cos(angle) * dist).toFloat()
            val y = cy + (Math.sin(angle) * dist).toFloat()
            drawCircle(
                color = colors[i % colors.size].copy(alpha = (1f - progress).coerceIn(0f, 1f)),
                radius = 5.dp.toPx(),
                center = Offset(x, y)
            )
        }
    }
}
