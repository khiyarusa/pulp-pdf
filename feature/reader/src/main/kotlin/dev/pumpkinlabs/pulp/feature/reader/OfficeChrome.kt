package dev.pumpkinlabs.pulp.feature.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.pumpkinlabs.pulp.core.ui.components.PulpIcon
import dev.pumpkinlabs.pulp.core.ui.components.PulpIconView
import dev.pumpkinlabs.pulp.core.ui.components.SpringPressBox
import dev.pumpkinlabs.pulp.core.ui.theme.ReadingPalette

@Composable
internal fun OfficeBar(
    palette: ReadingPalette,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val shape = RoundedCornerShape(24.dp)
    Box(
        modifier = modifier
            .clip(shape)
            .background(palette.chrome)
            .border(1.dp, palette.chromeInk.copy(alpha = 0.12f), shape),
    ) {
        content()
    }
}

@Composable
internal fun OfficeIconButton(
    icon: PulpIcon,
    contentDescription: String,
    testTag: String,
    palette: ReadingPalette,
    onClick: () -> Unit,
    enabled: Boolean = true,
    active: Boolean = false,
    filled: Boolean = false,
    size: Dp = 38.dp,
) {
    SpringPressBox(
        onClick = onClick,
        contentDescription = contentDescription,
        testTag = testTag,
        enabled = enabled,
    ) {
        Box(
            modifier = Modifier
                .size(size)
                .clip(CircleShape)
                .background(if (active) palette.accent.copy(alpha = 0.2f) else Color.Transparent),
            contentAlignment = Alignment.Center,
        ) {
            PulpIconView(
                icon = icon,
                contentDescription = null,
                tint = when {
                    !enabled -> palette.chromeInk.copy(alpha = 0.3f)
                    active -> palette.accent
                    else -> palette.chromeInk
                },
                size = if (size >= 40.dp) 21.dp else 19.dp,
                filled = filled,
                strokeWidth = 2f,
            )
        }
    }
}
