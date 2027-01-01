@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package dev.pumpkinlabs.pulp.core.ui.components

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.pumpkinlabs.pulp.core.ui.motion.LocalReduceMotion
import dev.pumpkinlabs.pulp.core.ui.motion.PulpMotion
import dev.pumpkinlabs.pulp.core.ui.theme.LocalPulpColors
import dev.pumpkinlabs.pulp.core.ui.theme.PulpColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Tiny in-memory LRU for decoded covers (≈ 8 MB) so the shelf scrolls without re-decoding. */
object CoverCache {
    private val cache = object : LruCache<String, ImageBitmap>(8 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap): Int = value.width * value.height * 4
    }

    fun get(key: String): ImageBitmap? = cache.get(key)

    fun put(key: String, bitmap: ImageBitmap) {
        cache.put(key, bitmap)
    }
}

/** Soft drifting gradient blobs that give the library its living background. */
@Composable
fun AnimatedBlobBackground(modifier: Modifier = Modifier, colors: PulpColors = LocalPulpColors.current) {
    val reduce = LocalReduceMotion.current
    // The first frame paints static blobs; the drifting gradients start one frame later so cold
    // start is not paying for three infinite transitions before the library is on screen.
    var animate by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        animate = true
    }
    if (reduce || !animate) {
        Canvas(modifier.fillMaxSize()) {
            drawCircle(Brush.radialGradient(listOf(colors.blobPumpkin, Color.Transparent), center = Offset(size.width * 0.15f, size.height * 0.12f), radius = size.width * 0.7f), radius = size.width * 0.7f, center = Offset(size.width * 0.15f, size.height * 0.12f))
            drawCircle(Brush.radialGradient(listOf(colors.blobAmber, Color.Transparent), center = Offset(size.width * 0.9f, size.height * 0.35f), radius = size.width * 0.6f), radius = size.width * 0.6f, center = Offset(size.width * 0.9f, size.height * 0.35f))
        }
        return
    }
    val transition = rememberInfiniteTransition(label = "blobs")
    val t1 by transition.animateFloat(0f, 1f, infiniteRepeatable(tween(21000, easing = LinearEasing), RepeatMode.Reverse), label = "blob1")
    val t2 by transition.animateFloat(0f, 1f, infiniteRepeatable(tween(27000, easing = LinearEasing), RepeatMode.Reverse), label = "blob2")
    val t3 by transition.animateFloat(0f, 1f, infiniteRepeatable(tween(24000, easing = LinearEasing), RepeatMode.Reverse), label = "blob3")
    Canvas(modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        val c1 = Offset(w * (0.08f + 0.12f * t1), h * (0.08f + 0.05f * t2))
        val c2 = Offset(w * (0.92f - 0.10f * t2), h * (0.28f + 0.08f * t3))
        val c3 = Offset(w * (0.20f + 0.15f * t3), h * (0.78f - 0.06f * t1))
        drawCircle(Brush.radialGradient(listOf(colors.blobPumpkin, Color.Transparent), center = c1, radius = w * 0.72f), radius = w * 0.72f, center = c1)
        drawCircle(Brush.radialGradient(listOf(colors.blobAmber, Color.Transparent), center = c2, radius = w * 0.62f), radius = w * 0.62f, center = c2)
        drawCircle(Brush.radialGradient(listOf(colors.blobBerry, Color.Transparent), center = c3, radius = w * 0.56f), radius = w * 0.56f, center = c3)
    }
}

/** Clickable surface with spring press feedback, long-press support and proper semantics. */
@Composable
fun SpringPressBox(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    testTag: String? = null,
    enabled: Boolean = true,
    onLongClick: (() -> Unit)? = null,
    pressedScale: Float = 0.96f,
    content: @Composable BoxScope.(pressed: Boolean) -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val reduce = LocalReduceMotion.current
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) pressedScale else 1f,
        animationSpec = if (reduce) tween(60) else PulpMotion.press,
        label = "pressScale",
    )
    var semanticModifier = modifier
        .graphicsLayer { scaleX = scale; scaleY = scale }
        .combinedClickable(
            interactionSource = interaction,
            indication = null,
            enabled = enabled,
            onClick = onClick,
            onLongClick = onLongClick,
        )
        .semantics {
            role = Role.Button
            if (contentDescription != null) this.contentDescription = contentDescription
        }
    if (testTag != null) semanticModifier = semanticModifier.testTag(testTag)
    Box(modifier = semanticModifier) {
        content(pressed)
    }
}

/** Glassy raised surface used for floating bars and sheets. */
@Composable
fun GlassSurface(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 24.dp,
    colors: PulpColors = LocalPulpColors.current,
    content: @Composable () -> Unit,
) {
    val shape = RoundedCornerShape(cornerRadius)
    Box(
        modifier = modifier
            .clip(shape)
            .background(colors.glass)
            .border(1.dp, colors.hairline.copy(alpha = 0.7f), shape),
    ) {
        content()
    }
}

/** Cover image loaded from the managed cover PNG with an LRU cache and soft paper fallback. */
@Composable
fun CoverArt(
    file: File?,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 14.dp,
    fallbackColor: Color = LocalPulpColors.current.hairline,
) {
    val key = file?.let { "${it.absolutePath}:${it.lastModified()}" }
    var bitmap by remember(key) { mutableStateOf(key?.let { CoverCache.get(it) }) }
    LaunchedEffect(key) {
        if (bitmap == null && file != null && key != null && file.exists()) {
            val loaded = withContext(Dispatchers.IO) {
                runCatching {
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFile(file.absolutePath, bounds)
                    var sample = 1
                    while (bounds.outWidth / (sample * 2) >= 360) sample *= 2
                    BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })
                }.getOrNull()
            }
            if (loaded != null) {
                val image = loaded.asImageBitmap()
                CoverCache.put(key, image)
                bitmap = image
            }
        }
    }
    val shape = RoundedCornerShape(cornerRadius)
    Box(modifier = modifier.clip(shape).background(fallbackColor)) {
        bitmap?.let { image ->
            Image(
                bitmap = image,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        }
    }
}

/** Animated progress bar with a travelling shimmer, used by the hero and shelf cards. */
@Composable
fun AnimatedProgressBar(
    progress: Float,
    modifier: Modifier = Modifier,
    height: Dp = 8.dp,
    track: Color = Color.White.copy(alpha = 0.28f),
    fillStart: Color = Color.White,
    fillEnd: Color = Color(0xFFFFE2B8),
) {
    val reduce = LocalReduceMotion.current
    val animated by animateFloatAsState(progress.coerceIn(0f, 1f), animationSpec = if (reduce) tween(80) else PulpMotion.slide, label = "progress")
    val transition = rememberInfiniteTransition(label = "shimmer")
    val shimmer by transition.animateFloat(0f, 1f, infiniteRepeatable(tween(1800, easing = LinearEasing), RepeatMode.Restart), label = "shimmer")
    Canvas(modifier.fillMaxWidth().height(height)) {
        val radius = size.height / 2f
        drawRoundRect(track, cornerRadius = androidx.compose.ui.geometry.CornerRadius(radius, radius))
        val fillWidth = (size.width * animated).coerceAtLeast(if (animated > 0.01f) size.height else 0f)
        if (fillWidth > 0f) {
            val brush = Brush.horizontalGradient(listOf(fillStart, fillEnd), startX = 0f, endX = fillWidth)
            drawRoundRect(brush, size = androidx.compose.ui.geometry.Size(fillWidth, size.height), cornerRadius = androidx.compose.ui.geometry.CornerRadius(radius, radius))
            if (!reduce && animated > 0.02f) {
                val x = ((shimmer * 1.4f) - 0.2f) * fillWidth
                val shimmerWidth = fillWidth * 0.22f
                drawRoundRect(
                    Brush.horizontalGradient(
                        listOf(Color.Transparent, Color.White.copy(alpha = 0.45f), Color.Transparent),
                        startX = x - shimmerWidth,
                        endX = x + shimmerWidth,
                    ),
                    topLeft = Offset(0f, 0f),
                    size = androidx.compose.ui.geometry.Size(fillWidth, size.height),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(radius, radius),
                )
            }
        }
    }
}

/** Small springy pill used for filters, language and sort controls. */
@Composable
fun PulpPill(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    testTag: String? = null,
    contentDescription: String? = null,
    leading: (@Composable () -> Unit)? = null,
) {
    val colors = LocalPulpColors.current
    val reduce = LocalReduceMotion.current
    val background by animateColorAsState(
        targetValue = if (selected) colors.pumpkin else colors.paperRaised,
        animationSpec = if (reduce) tween(60) else androidx.compose.animation.core.spring(dampingRatio = 0.85f, stiffness = 260f),
        label = "pillBg",
    )
    val foreground by animateColorAsState(
        targetValue = if (selected) Color.White else colors.inkMuted,
        animationSpec = if (reduce) tween(60) else androidx.compose.animation.core.spring(dampingRatio = 0.85f, stiffness = 260f),
        label = "pillFg",
    )
    SpringPressBox(
        onClick = onClick,
        modifier = modifier,
        contentDescription = contentDescription ?: text,
        testTag = testTag,
    ) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .background(background)
                .border(1.dp, if (selected) Color.Transparent else colors.hairline, RoundedCornerShape(999.dp)),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                leading?.invoke()
                Text(
                    text = text,
                    color = foreground,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                )
            }
        }
    }
}

/** Full-size backdrop used behind sheets; fades in and dismisses on tap. */
@Composable
fun SheetScrim(visible: Boolean, onClick: () -> Unit) {
    val colors = LocalPulpColors.current
    val alpha by animateFloatAsState(if (visible) 0.42f else 0f, animationSpec = tween(220), label = "scrim")
    if (alpha > 0.005f) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = alpha))
                .combinedClickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick),
        )
    }
}
