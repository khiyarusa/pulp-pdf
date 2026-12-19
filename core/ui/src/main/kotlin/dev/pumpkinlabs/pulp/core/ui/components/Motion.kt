package dev.pumpkinlabs.pulp.core.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Lightweight motion vocabulary shared by Pulp screens (spring press, pulse skeleton, easing). */
object PulpMotion {
    const val FAST_MS = 160
    const val MEDIUM_MS = 240
    const val SLOW_MS = 420
    const val PRESSED_SCALE = 0.965f
}

/**
 * Clickable modifier with a subtle spring press-scale feedback. Uses the standard local ripple
 * indication and keeps 48dp touch targets; the scale layer is GPU-only (no recomposition per frame).
 */
@Composable
fun Modifier.pulpClickable(
    enabled: Boolean = true,
    role: Role? = null,
    pressedScale: Float = PulpMotion.PRESSED_SCALE,
    onClick: () -> Unit,
): Modifier {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) pressedScale else 1f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 700f),
        label = "pulpPress",
    )
    return this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .clickable(
            interactionSource = interaction,
            indication = LocalIndication.current,
            enabled = enabled,
            role = role,
            onClick = onClick,
        )
}

/** Combined click + long-press variant with the same spring press feedback. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Modifier.pulpCombinedClickable(
    enabled: Boolean = true,
    pressedScale: Float = PulpMotion.PRESSED_SCALE,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
): Modifier {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) pressedScale else 1f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 700f),
        label = "pulpPress",
    )
    return this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .combinedClickable(
            interactionSource = interaction,
            indication = LocalIndication.current,
            enabled = enabled,
            onClick = onClick,
            onLongClick = onLongClick,
        )
}

/** Shared pulse alpha for shimmer/skeleton groups (one animation per screen, not per placeholder). */
@Composable
fun rememberPulpPulseAlpha(periodMs: Int = 1100): Float {
    val transition = rememberInfiniteTransition(label = "pulpPulse")
    val alpha by transition.animateFloat(
        initialValue = 0.34f,
        targetValue = 0.78f,
        animationSpec = infiniteRepeatable(
            animation = tween(periodMs / 2, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "pulpPulseAlpha",
    )
    return alpha
}

/** Rounded loading placeholder with a calm pulse; pass a shared [alpha] to avoid many animations. */
@Composable
fun PulpSkeleton(
    modifier: Modifier,
    alpha: Float,
    shape: RoundedCornerShape = RoundedCornerShape(14.dp),
) {
    androidx.compose.foundation.layout.Box(
        modifier = modifier
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = alpha)),
    )
}
