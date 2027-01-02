package dev.pumpkinlabs.pulp.feature.reader

import android.graphics.drawable.AnimatedImageDrawable
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.annotation.RequiresApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.pumpkinlabs.pulp.core.ui.components.PulpIcon
import dev.pumpkinlabs.pulp.core.ui.i18n.LocalPulpStrings
import dev.pumpkinlabs.pulp.core.ui.theme.readingPalette
import kotlin.math.roundToInt

/** Full-screen image viewer: pinch/double-tap zoom, pan, and animated GIF/WebP playback. */
@Composable
fun ImageScreen(
    documentId: String,
    onBack: () -> Unit,
    viewModel: ImageViewModel = viewModel(key = "image-$documentId", factory = ImageViewModel.factory(documentId)),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val strings = LocalPulpStrings.current
    val palette = remember(state.readingTheme) { readingPalette(state.readingTheme) }
    var zoom by remember { mutableStateOf(ZoomState()) }
    var viewport by remember { mutableStateOf(Size.Zero) }

    BackHandler {
        if (zoom.zoom > 1.05f) zoom = ZoomState() else onBack()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .testTag("image_root"),
    ) {
        val error = state.error
        when {
            error != null -> ReflowErrorState(
                error = error,
                strings = strings,
                palette = palette,
                onRetry = viewModel::retry,
                onBack = onBack,
            )
            state.loading -> ReflowLoadingState(strings, palette)
            else -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .onSizeChanged { viewport = it.toSize() }
                        .pointerInput(Unit) {
                            detectTransformGestures { centroid, pan, zoomChange, _ ->
                                zoom = ZoomMath.transform(zoom, zoomChange, pan, centroid, viewport)
                            }
                        }
                        .pointerInput(Unit) {
                            detectTapGestures(onDoubleTap = { tap ->
                                zoom = ZoomMath.doubleTap(zoom, tap, viewport)
                            })
                        }
                        .graphicsLayer {
                            scaleX = zoom.zoom
                            scaleY = zoom.zoom
                            translationX = zoom.offset.x
                            translationY = zoom.offset.y
                        }
                        .testTag("image_canvas"),
                ) {
                    val animated = state.animated
                    val bitmap = state.bitmap
                    if (animated != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        if (animated is AnimatedImageDrawable) {
                            AnimatedImage(
                                drawable = animated,
                                modifier = Modifier.fillMaxSize().testTag("image_animated"),
                            )
                        }
                    } else if (bitmap != null) {
                        Image(
                            bitmap = bitmap.asImageBitmap(),
                            contentDescription = state.document?.title,
                            modifier = Modifier.fillMaxSize().testTag("image_still"),
                            contentScale = ContentScale.Fit,
                        )
                    }
                }
                OfficeBar(
                    palette = palette,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .statusBarsPadding()
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                        .fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OfficeIconButton(
                            icon = PulpIcon.BACK,
                            contentDescription = strings.backAction,
                            testTag = "image_back",
                            palette = palette,
                            onClick = onBack,
                            size = 36.dp,
                        )
                        Column(modifier = Modifier.weight(1f).padding(horizontal = 6.dp)) {
                            Text(
                                text = state.document?.title ?: strings.imageWord,
                                style = MaterialTheme.typography.titleSmall,
                                color = palette.chromeInk,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (state.pixelWidth > 0 && state.pixelHeight > 0) {
                                Text(
                                    text = "${strings.num(state.pixelWidth)} × ${strings.num(state.pixelHeight)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.inkMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
                OfficeBar(
                    palette = palette,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                        .fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        OfficeIconButton(
                            icon = PulpIcon.MINUS,
                            contentDescription = strings.zoomOut,
                            testTag = "image_zoom_out",
                            palette = palette,
                            onClick = { zoom = ZoomMath.stepZoom(zoom, 0.8f, viewport) },
                            enabled = zoom.zoom > 1.001f,
                            size = 36.dp,
                        )
                        Text(
                            text = strings.zoomPercent((zoom.zoom * 100f).roundToInt()),
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.chromeInk,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.weight(1f),
                        )
                        OfficeIconButton(
                            icon = PulpIcon.PLUS,
                            contentDescription = strings.zoomIn,
                            testTag = "image_zoom_in",
                            palette = palette,
                            onClick = { zoom = ZoomMath.stepZoom(zoom, 1.25f, viewport) },
                            enabled = zoom.zoom < ZoomMath.MAX_ZOOM - 0.001f,
                            size = 36.dp,
                        )
                    }
                }
            }
        }
    }
}

/** Draws an [AnimatedImageDrawable] fitted to the box, advancing frames with the compose clock. */
@RequiresApi(Build.VERSION_CODES.P)
@Composable
private fun AnimatedImage(drawable: AnimatedImageDrawable, modifier: Modifier = Modifier) {
    var frame by remember(drawable) { mutableLongStateOf(0L) }
    LaunchedEffect(drawable) {
        drawable.repeatCount = AnimatedImageDrawable.REPEAT_INFINITE
        if (!drawable.isRunning) drawable.start()
        while (true) {
            withFrameNanos { time -> frame = time }
        }
    }
    Box(
        modifier = modifier.drawBehind {
            val tick = frame
            val intrinsicWidth = drawable.intrinsicWidth.toFloat()
            val intrinsicHeight = drawable.intrinsicHeight.toFloat()
            if (tick < 0L || intrinsicWidth <= 0f || intrinsicHeight <= 0f) return@drawBehind
            val scale = minOf(size.width / intrinsicWidth, size.height / intrinsicHeight)
            val width = (intrinsicWidth * scale).toInt()
            val height = (intrinsicHeight * scale).toInt()
            val left = ((size.width - width) / 2f).toInt()
            val top = ((size.height - height) / 2f).toInt()
            drawable.setBounds(left, top, left + width, top + height)
            drawIntoCanvas { canvas -> drawable.draw(canvas.nativeCanvas) }
        },
    )
}
