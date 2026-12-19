package dev.pumpkinlabs.pulp.core.common.model

import dev.pumpkinlabs.pulp.core.common.annotation.AnnotationGeometry
import dev.pumpkinlabs.pulp.core.common.annotation.ColorPalette
import kotlinx.serialization.Serializable

@Serializable
enum class BrushKind {
    BALLPOINT,
    FINE_PEN,
    PENCIL,
    INK_PEN,
    BRUSH,
    MARKER,
    HIGHLIGHTER,
    SPRAY,
    SHAPE,
    TEXT,
}

@Serializable
enum class BrushTexture { SMOOTH, GRAINY, TEXTURED, WET }

@Serializable
enum class AnnotationType {
    INK,
    HIGHLIGHT_TEXT,
    HIGHLIGHT_FREEFORM,
    SPRAY,
    LINE,
    ARROW,
    RECTANGLE,
    ROUNDED_RECTANGLE,
    CIRCLE,
    ELLIPSE,
    TRIANGLE,
    POLYGON,
    STICKY_NOTE,
    TEXT_BOX,
    IMAGE,
    SIGNATURE,
    STAMP,
}

@Serializable
data class AnnotationStyle(
    /** Unsigned 32-bit ARGB stored as Long for lossless serialization. */
    val colorArgb: Long = 0xFFD96B1F,
    val alpha: Float = 1f,
    val widthPt: Float = 2.5f,
    val brush: BrushKind = BrushKind.BALLPOINT,
    val texture: BrushTexture = BrushTexture.SMOOTH,
    val smoothing: Float = 0.35f,
    val pressureEnabled: Boolean = true,
    val taper: Boolean = true,
    val fontSizePt: Float = 12f,
    val fillColorArgb: Long? = null,
    val seed: Long = 0,
) {
    fun normalized(): AnnotationStyle = copy(
        alpha = alpha.coerceIn(0.02f, 1f),
        widthPt = widthPt.coerceIn(0.25f, 144f),
        smoothing = smoothing.coerceIn(0f, 0.95f),
        fontSizePt = fontSizePt.coerceIn(4f, 144f),
    )
}

/**
 * A point in annotation page space. Coordinates are in PDF points measured from the top-left
 * of the page as presented by PDFium (intrinsic page rotation applied). [pressure] is 0..1 and
 * [tilt] is -1..1 (0 when the input device does not report tilt).
 */
@Serializable
data class StrokePoint(
    val x: Float,
    val y: Float,
    val pressure: Float = 0.5f,
    val tilt: Float = 0f,
    val timestampMs: Long = 0L,
)

/** Axis-aligned rectangle in PDF points, origin top-left. */
@Serializable
data class PageBox(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f

    fun normalized(): PageBox = PageBox(
        minOf(left, right), minOf(top, bottom), maxOf(left, right), maxOf(top, bottom),
    )

    fun contains(x: Float, y: Float, tolerance: Float = 0f): Boolean =
        x >= left - tolerance && x <= right + tolerance && y >= top - tolerance && y <= bottom + tolerance

    companion object {
        fun fromPoints(points: List<StrokePoint>): PageBox {
            if (points.isEmpty()) return PageBox(0f, 0f, 0f, 0f)
            var l = Float.POSITIVE_INFINITY
            var t = Float.POSITIVE_INFINITY
            var r = Float.NEGATIVE_INFINITY
            var b = Float.NEGATIVE_INFINITY
            for (p in points) {
                if (p.x < l) l = p.x
                if (p.y < t) t = p.y
                if (p.x > r) r = p.x
                if (p.y > b) b = p.y
            }
            return PageBox(l, t, r, b)
        }

        fun fromTwoPoints(a: StrokePoint, b: StrokePoint): PageBox =
            PageBox(minOf(a.x, b.x), minOf(a.y, b.y), maxOf(a.x, b.x), maxOf(a.y, b.y))
    }
}

@Serializable
enum class Tool {
    // Pens and brushes
    BALLPOINT,
    FINE_PEN,
    PENCIL,
    INK_PEN,
    BRUSH,
    MARKER,
    HIGHLIGHTER,
    HIGHLIGHTER_TEXT,
    HIGHLIGHTER_FREEFORM,
    SPRAY,
    CALLIGRAPHY_PEN,
    SOFT_BRUSH,
    CHISEL_MARKER,
    CHARCOAL,
    PASTEL_HIGHLIGHTER,
    // Erasers
    ERASER_STROKE,
    ERASER_PIXEL,
    // Shapes
    LINE,
    ARROW,
    RECTANGLE,
    ROUNDED_RECTANGLE,
    CIRCLE,
    ELLIPSE,
    TRIANGLE,
    POLYGON,
    FREEFORM_SHAPE,
    RULER,
    // Objects
    STICKY_NOTE,
    TEXT_BOX,
    IMAGE,
    SIGNATURE,
    STAMP,
    // Transient
    LASER_POINTER,
    ;

    val isDrawingStroke: Boolean
        get() = this in setOf(
            BALLPOINT, FINE_PEN, PENCIL, INK_PEN, BRUSH, MARKER, HIGHLIGHTER,
            HIGHLIGHTER_FREEFORM, SPRAY, CALLIGRAPHY_PEN, SOFT_BRUSH, CHISEL_MARKER,
            CHARCOAL, PASTEL_HIGHLIGHTER, FREEFORM_SHAPE,
        )

    val isShape: Boolean
        get() = this in setOf(
            LINE, ARROW, RECTANGLE, ROUNDED_RECTANGLE, CIRCLE, ELLIPSE, TRIANGLE, POLYGON, RULER,
        )

    val isEraser: Boolean get() = this == ERASER_STROKE || this == ERASER_PIXEL

    val isTextAware: Boolean get() = this == HIGHLIGHTER_TEXT
}

@Serializable
enum class AnnotationMode { READING, DRAWING, SELECTION, EDIT, PRESENTATION }

/**
 * A single annotation. The geometry is stored in PDF points and is independent of zoom, scroll,
 * density and viewer rotation.
 */
@Serializable
data class Annotation(
    val id: String,
    val documentId: String,
    val pageIndex: Int,
    val type: AnnotationType,
    val style: AnnotationStyle = AnnotationStyle(),
    /** Defining points. For boxed objects: top-left then bottom-right. */
    val points: List<StrokePoint> = emptyList(),
    /** Optional rectangles for text highlights, in page points. */
    val rects: List<PageBox> = emptyList(),
    val text: String = "",
    val imageBytes: ByteArray? = null,
    val imageMime: String = "image/png",
    val rotationDeg: Float = 0f,
    val zIndex: Int = 0,
    val groupId: String? = null,
    val locked: Boolean = false,
    val pageWidthPt: Float = 595f,
    val pageHeightPt: Float = 842f,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
) {
    val bounds: PageBox get() = AnnotationGeometry.bounds(this)

    val isBoxed: Boolean
        get() = AnnotationGeometry.isBoxed(type)

    val isHighlight: Boolean
        get() = type == AnnotationType.HIGHLIGHT_TEXT || type == AnnotationType.HIGHLIGHT_FREEFORM

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is Annotation) return false
        return id == other.id && documentId == other.documentId && pageIndex == other.pageIndex &&
            type == other.type && style == other.style && points == other.points &&
            rects == other.rects && text == other.text && imageBytes.contentEquals(other.imageBytes) &&
            imageMime == other.imageMime && rotationDeg == other.rotationDeg &&
            zIndex == other.zIndex && groupId == other.groupId && locked == other.locked &&
            pageWidthPt == other.pageWidthPt && pageHeightPt == other.pageHeightPt &&
            createdAt == other.createdAt && updatedAt == other.updatedAt
    }

    override fun hashCode(): Int {
        var result = id.hashCode()
        result = 31 * result + documentId.hashCode()
        result = 31 * result + pageIndex
        result = 31 * result + type.hashCode()
        result = 31 * result + style.hashCode()
        result = 31 * result + points.hashCode()
        result = 31 * result + rects.hashCode()
        result = 31 * result + text.hashCode()
        result = 31 * result + (imageBytes?.contentHashCode() ?: 0)
        result = 31 * result + imageMime.hashCode()
        result = 31 * result + rotationDeg.hashCode()
        result = 31 * result + zIndex
        result = 31 * result + (groupId?.hashCode() ?: 0)
        result = 31 * result + locked.hashCode()
        result = 31 * result + pageWidthPt.hashCode()
        result = 31 * result + pageHeightPt.hashCode()
        result = 31 * result + createdAt.hashCode()
        result = 31 * result + updatedAt.hashCode()
        return result
    }
}

@Serializable
data class AnnotationSummary(
    val id: String,
    val documentId: String,
    val pageIndex: Int,
    val type: AnnotationType,
    val text: String,
    val colorArgb: Long,
    val createdAt: Long,
    val updatedAt: Long,
    val bounds: PageBox,
)

/** Default style values for each pen/brush. Widths are in PDF points. */
object AnnotationPresets {
    val favoriteColors: List<Long> = ColorPalette.curatedFavorites

    fun defaultStyle(tool: Tool): AnnotationStyle = when (tool) {
        Tool.BALLPOINT -> AnnotationStyle(
            colorArgb = 0xFF1F2328, widthPt = 2.2f, brush = BrushKind.BALLPOINT,
            smoothing = 0.3f, taper = true,
        )
        Tool.FINE_PEN -> AnnotationStyle(
            colorArgb = 0xFF1F2328, widthPt = 1.1f, brush = BrushKind.FINE_PEN,
            smoothing = 0.2f, taper = false,
        )
        Tool.PENCIL -> AnnotationStyle(
            colorArgb = 0xFF4E4A45, alpha = 0.82f, widthPt = 2.0f, brush = BrushKind.PENCIL,
            texture = BrushTexture.GRAINY, smoothing = 0.25f, taper = true,
        )
        Tool.INK_PEN -> AnnotationStyle(
            colorArgb = 0xFF17233D, widthPt = 2.8f, brush = BrushKind.INK_PEN,
            texture = BrushTexture.WET, smoothing = 0.4f, taper = true,
        )
        Tool.BRUSH -> AnnotationStyle(
            colorArgb = 0xFFD96B1F, alpha = 0.92f, widthPt = 9f, brush = BrushKind.BRUSH,
            texture = BrushTexture.TEXTURED, smoothing = 0.35f, taper = true,
        )
        Tool.MARKER -> AnnotationStyle(
            colorArgb = 0xFFE07A2F, alpha = 0.78f, widthPt = 14f, brush = BrushKind.MARKER,
            smoothing = 0.3f, taper = false,
        )
        Tool.HIGHLIGHTER -> AnnotationStyle(
            colorArgb = 0xFFFFC107, alpha = 0.36f, widthPt = 16f, brush = BrushKind.HIGHLIGHTER,
            smoothing = 0.3f, taper = false,
        )
        Tool.HIGHLIGHTER_TEXT -> AnnotationStyle(
            colorArgb = 0xFFFFC107, alpha = 0.38f, widthPt = 12f, brush = BrushKind.HIGHLIGHTER,
            smoothing = 0.5f, taper = false,
        )
        Tool.HIGHLIGHTER_FREEFORM -> AnnotationStyle(
            colorArgb = 0xFFFFD54F, alpha = 0.38f, widthPt = 15f, brush = BrushKind.HIGHLIGHTER,
            smoothing = 0.45f, taper = false,
        )
        Tool.SPRAY -> AnnotationStyle(
            colorArgb = 0xFF8E24AA, alpha = 0.75f, widthPt = 26f, brush = BrushKind.SPRAY,
            smoothing = 0.15f, taper = false,
        )
        Tool.CALLIGRAPHY_PEN -> AnnotationStyle(
            colorArgb = 0xFF1E3A8A, widthPt = 4f, brush = BrushKind.INK_PEN,
            texture = BrushTexture.WET, smoothing = 0.45f, pressureEnabled = true, taper = false,
        )
        Tool.SOFT_BRUSH -> AnnotationStyle(
            colorArgb = 0xFF2563EB, alpha = 0.88f, widthPt = 18f, brush = BrushKind.BRUSH,
            texture = BrushTexture.TEXTURED, smoothing = 0.5f, pressureEnabled = true, taper = true,
        )
        Tool.CHISEL_MARKER -> AnnotationStyle(
            colorArgb = 0xFFEA580C, alpha = 0.72f, widthPt = 22f, brush = BrushKind.MARKER,
            texture = BrushTexture.SMOOTH, smoothing = 0.25f, pressureEnabled = false, taper = false,
        )
        Tool.CHARCOAL -> AnnotationStyle(
            colorArgb = 0xFF3F4650, alpha = 0.8f, widthPt = 6f, brush = BrushKind.PENCIL,
            texture = BrushTexture.GRAINY, smoothing = 0.2f, pressureEnabled = true, taper = true,
        )
        Tool.PASTEL_HIGHLIGHTER -> AnnotationStyle(
            colorArgb = 0xFFC084FC, alpha = 0.32f, widthPt = 20f, brush = BrushKind.HIGHLIGHTER,
            texture = BrushTexture.SMOOTH, smoothing = 0.45f, pressureEnabled = false, taper = false,
        )
        Tool.LINE, Tool.ARROW, Tool.RULER -> AnnotationStyle(
            colorArgb = 0xFF1F2328, widthPt = 2.2f, brush = BrushKind.SHAPE, taper = false,
        )
        Tool.RECTANGLE, Tool.ROUNDED_RECTANGLE, Tool.CIRCLE, Tool.ELLIPSE, Tool.TRIANGLE -> AnnotationStyle(
            colorArgb = 0xFFD96B1F, widthPt = 2.4f, brush = BrushKind.SHAPE, taper = false,
        )
        Tool.POLYGON, Tool.FREEFORM_SHAPE -> AnnotationStyle(
            colorArgb = 0xFFD96B1F, alpha = 0.9f, widthPt = 2.4f, brush = BrushKind.SHAPE, taper = false,
        )
        Tool.STICKY_NOTE -> AnnotationStyle(
            colorArgb = 0xFFFFD45A, widthPt = 1.2f, brush = BrushKind.TEXT, fontSizePt = 11f,
        )
        Tool.TEXT_BOX -> AnnotationStyle(
            colorArgb = 0xFF1F2328, widthPt = 1f, brush = BrushKind.TEXT, fontSizePt = 13f,
        )
        Tool.STAMP -> AnnotationStyle(
            colorArgb = 0xFFC62828, alpha = 0.85f, widthPt = 2f, brush = BrushKind.SHAPE, fontSizePt = 14f,
        )
        Tool.IMAGE, Tool.SIGNATURE -> AnnotationStyle(
            colorArgb = 0xFF1F2328, widthPt = 1f, brush = BrushKind.SHAPE,
        )
        Tool.ERASER_STROKE -> AnnotationStyle(
            colorArgb = 0xFF50463C, widthPt = 18f, brush = BrushKind.SHAPE, taper = false, pressureEnabled = false,
        )
        Tool.ERASER_PIXEL -> AnnotationStyle(
            colorArgb = 0xFF50463C, widthPt = 12f, brush = BrushKind.SHAPE, taper = false, pressureEnabled = false,
        )
        Tool.LASER_POINTER -> AnnotationStyle()
    }

    fun typeFor(tool: Tool): AnnotationType? = when (tool) {
        Tool.BALLPOINT, Tool.FINE_PEN, Tool.PENCIL, Tool.INK_PEN, Tool.BRUSH, Tool.MARKER,
        Tool.HIGHLIGHTER, Tool.POLYGON, Tool.FREEFORM_SHAPE, Tool.CALLIGRAPHY_PEN,
        Tool.SOFT_BRUSH, Tool.CHISEL_MARKER, Tool.CHARCOAL -> AnnotationType.INK
        Tool.HIGHLIGHTER_TEXT -> AnnotationType.HIGHLIGHT_TEXT
        Tool.HIGHLIGHTER_FREEFORM, Tool.PASTEL_HIGHLIGHTER -> AnnotationType.HIGHLIGHT_FREEFORM
        Tool.SPRAY -> AnnotationType.SPRAY
        Tool.LINE, Tool.RULER -> AnnotationType.LINE
        Tool.ARROW -> AnnotationType.ARROW
        Tool.RECTANGLE -> AnnotationType.RECTANGLE
        Tool.ROUNDED_RECTANGLE -> AnnotationType.ROUNDED_RECTANGLE
        Tool.CIRCLE -> AnnotationType.CIRCLE
        Tool.ELLIPSE -> AnnotationType.ELLIPSE
        Tool.TRIANGLE -> AnnotationType.TRIANGLE
        Tool.STICKY_NOTE -> AnnotationType.STICKY_NOTE
        Tool.TEXT_BOX -> AnnotationType.TEXT_BOX
        Tool.IMAGE -> AnnotationType.IMAGE
        Tool.SIGNATURE -> AnnotationType.SIGNATURE
        Tool.STAMP -> AnnotationType.STAMP
        Tool.ERASER_STROKE, Tool.ERASER_PIXEL, Tool.LASER_POINTER -> null
    }
}
