package dev.pumpkinlabs.pulp.core.pdf.editor

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import dev.pumpkinlabs.pulp.core.common.export.OverlayAnchor
import dev.pumpkinlabs.pulp.core.common.export.OverlayTextFormatter
import dev.pumpkinlabs.pulp.core.common.export.TextOverlaySpec
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Renders headers, footers, page numbers, watermarks and free text overlays with Android's text
 * stack (full Persian/Arabic shaping and CJK support), producing a transparent bitmap that is
 * embedded as a flattened image overlay by PDFBox.
 */
object OverlayBitmapRenderer {

    fun render(
        pageIndex0: Int,
        totalPages: Int,
        pageWidthPt: Float,
        pageHeightPt: Float,
        specs: List<TextOverlaySpec>,
        documentTitle: String,
        scale: Float = 2f,
    ): Bitmap? {
        val active = specs.filter { OverlayTextFormatter.shouldDrawOnPage(it, pageIndex0) && it.text.isNotBlank() }
        if (active.isEmpty()) return null
        val safeScale = scale.coerceIn(0.5f, 4f)
        val w = (pageWidthPt * safeScale).roundToInt().coerceAtLeast(1)
        val h = (pageHeightPt * safeScale).roundToInt().coerceAtLeast(1)
        if (w.toLong() * h.toLong() > 24_000_000L) return null
        return try {
            val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            canvas.scale(safeScale, safeScale)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textAlign = Paint.Align.LEFT
                typeface = Typeface.create("sans-serif", Typeface.NORMAL)
            }
            for (spec in active) {
                drawSpec(canvas, paint, spec, pageIndex0, totalPages, pageWidthPt, pageHeightPt, documentTitle)
            }
            bitmap
        } catch (e: OutOfMemoryError) {
            null
        }
    }

    private fun drawSpec(
        canvas: Canvas,
        paint: Paint,
        spec: TextOverlaySpec,
        pageIndex0: Int,
        totalPages: Int,
        pageW: Float,
        pageH: Float,
        title: String,
    ) {
        val text = OverlayTextFormatter.expand(spec.text, pageIndex0 + 1, totalPages, title)
        val colorInt = spec.colorArgb.toInt()
        val alpha = (Color.alpha(colorInt) / 255f * spec.opacity.coerceIn(0f, 1f) * 255f).roundToInt().coerceIn(0, 255)
        paint.color = (colorInt and 0x00FFFFFF) or (alpha shl 24)
        paint.typeface = Typeface.create("sans-serif", if (spec.bold) Typeface.BOLD else Typeface.NORMAL)
        paint.textSize = spec.fontSizePt.coerceIn(4f, 240f)
        paint.textAlign = Paint.Align.LEFT

        val margin = spec.marginPt.coerceIn(4f, min(pageW, pageH) * 0.25f)
        val availableWidth = (pageW - margin * 2f).coerceAtLeast(20f)

        when (spec.anchor) {
            OverlayAnchor.HEADER_LEFT, OverlayAnchor.HEADER_CENTER, OverlayAnchor.HEADER_RIGHT -> {
                fitTextSize(paint, text, availableWidth)
                val x = when (spec.anchor) {
                    OverlayAnchor.HEADER_LEFT -> margin
                    OverlayAnchor.HEADER_CENTER -> pageW / 2f
                    else -> pageW - margin
                }
                paint.textAlign = when (spec.anchor) {
                    OverlayAnchor.HEADER_LEFT -> Paint.Align.LEFT
                    OverlayAnchor.HEADER_CENTER -> Paint.Align.CENTER
                    else -> Paint.Align.RIGHT
                }
                canvas.drawText(text, x, margin + paint.textSize, paint)
            }
            OverlayAnchor.FOOTER_LEFT, OverlayAnchor.FOOTER_CENTER, OverlayAnchor.FOOTER_RIGHT -> {
                fitTextSize(paint, text, availableWidth)
                val x = when (spec.anchor) {
                    OverlayAnchor.FOOTER_LEFT -> margin
                    OverlayAnchor.FOOTER_CENTER -> pageW / 2f
                    else -> pageW - margin
                }
                paint.textAlign = when (spec.anchor) {
                    OverlayAnchor.FOOTER_LEFT -> Paint.Align.LEFT
                    OverlayAnchor.FOOTER_CENTER -> Paint.Align.CENTER
                    else -> Paint.Align.RIGHT
                }
                canvas.drawText(text, x, pageH - margin, paint)
            }
            OverlayAnchor.WATERMARK_CENTER -> {
                fitTextSize(paint, text, availableWidth * 1.15f)
                paint.textAlign = Paint.Align.CENTER
                val save = canvas.save()
                canvas.rotate(spec.rotationDeg.takeIf { it != 0f } ?: -32f, pageW / 2f, pageH / 2f)
                canvas.drawText(text, pageW / 2f, pageH / 2f + paint.textSize * 0.35f, paint)
                canvas.restoreToCount(save)
            }
            OverlayAnchor.CUSTOM -> {
                fitTextSize(paint, text, availableWidth)
                val x = spec.xNorm.coerceIn(0f, 1f) * pageW
                val y = spec.yNorm.coerceIn(0f, 1f) * pageH
                val save = canvas.save()
                if (spec.rotationDeg != 0f) canvas.rotate(spec.rotationDeg, x, y)
                paint.textAlign = Paint.Align.CENTER
                canvas.drawText(text, x, y + paint.textSize * 0.35f, paint)
                canvas.restoreToCount(save)
            }
        }
    }

    private fun fitTextSize(paint: Paint, text: String, maxWidth: Float) {
        val measured = paint.measureText(text)
        if (measured > maxWidth && measured > 0f) {
            paint.textSize = (paint.textSize * (maxWidth / measured)).coerceAtLeast(4f)
        }
    }
}
