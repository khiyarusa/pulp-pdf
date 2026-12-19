package dev.pumpkinlabs.pulp.core.common.annotation

import dev.pumpkinlabs.pulp.core.common.model.Annotation
import dev.pumpkinlabs.pulp.core.common.model.AnnotationMode
import dev.pumpkinlabs.pulp.core.common.model.AnnotationPresets
import dev.pumpkinlabs.pulp.core.common.model.AnnotationStyle
import dev.pumpkinlabs.pulp.core.common.model.AnnotationType
import dev.pumpkinlabs.pulp.core.common.model.ReaderPreferences
import dev.pumpkinlabs.pulp.core.common.model.Tool

/** Which primary size control a tool or selection should show in the tool settings sheet. */
enum class SizeControl { STROKE_WIDTH, FONT_SIZE, NONE }

/**
 * Pure tool/brush configuration policy. Every tool owns an independent style; ranges are bounded
 * per tool so strokes can be adjusted predictably without switching controls or creating invalid
 * widths. Kept free of Android/Compose types so the state transitions are unit-tested.
 */
object ToolStylePolicy {

    val WIDTH_TOOLS: Set<Tool> = setOf(
        Tool.BALLPOINT, Tool.FINE_PEN, Tool.PENCIL, Tool.INK_PEN, Tool.BRUSH, Tool.MARKER,
        Tool.HIGHLIGHTER, Tool.HIGHLIGHTER_FREEFORM, Tool.SPRAY,
        Tool.CALLIGRAPHY_PEN, Tool.SOFT_BRUSH, Tool.CHISEL_MARKER, Tool.CHARCOAL, Tool.PASTEL_HIGHLIGHTER,
        Tool.ERASER_STROKE, Tool.ERASER_PIXEL,
        Tool.LINE, Tool.ARROW, Tool.RULER, Tool.RECTANGLE, Tool.ROUNDED_RECTANGLE,
        Tool.CIRCLE, Tool.ELLIPSE, Tool.TRIANGLE, Tool.POLYGON, Tool.FREEFORM_SHAPE,
        Tool.STAMP,
    )

    val FONT_TOOLS: Set<Tool> = setOf(Tool.STICKY_NOTE, Tool.TEXT_BOX, Tool.STAMP)

    fun widthRange(tool: Tool): ClosedFloatingPointRange<Float> = when (tool) {
        Tool.FINE_PEN -> 0.25f..8f
        Tool.BALLPOINT, Tool.INK_PEN -> 0.5f..16f
        Tool.PENCIL -> 0.5f..20f
        Tool.BRUSH -> 1f..64f
        Tool.MARKER -> 2f..48f
        Tool.HIGHLIGHTER, Tool.HIGHLIGHTER_FREEFORM, Tool.HIGHLIGHTER_TEXT -> 4f..48f
        Tool.PASTEL_HIGHLIGHTER -> 8f..56f
        Tool.CALLIGRAPHY_PEN -> 0.5f..18f
        Tool.SOFT_BRUSH -> 2f..80f
        Tool.CHISEL_MARKER -> 4f..56f
        Tool.CHARCOAL -> 1f..24f
        Tool.SPRAY -> 6f..72f
        Tool.ERASER_STROKE -> 4f..64f
        Tool.ERASER_PIXEL -> 2f..48f
        Tool.LINE, Tool.ARROW, Tool.RULER, Tool.RECTANGLE, Tool.ROUNDED_RECTANGLE,
        Tool.CIRCLE, Tool.ELLIPSE, Tool.TRIANGLE, Tool.POLYGON, Tool.FREEFORM_SHAPE -> 0.5f..16f
        Tool.STAMP -> 0.5f..8f
        else -> 0.5f..48f
    }

    fun fontRange(tool: Tool): ClosedFloatingPointRange<Float> = when (tool) {
        Tool.STICKY_NOTE -> 8f..28f
        Tool.TEXT_BOX -> 8f..48f
        Tool.STAMP -> 8f..32f
        else -> 6f..48f
    }

    fun sizeControl(tool: Tool?): SizeControl = when {
        tool == null -> SizeControl.NONE
        // Stamps carry both a border and text; the text size is the user-facing primary control.
        tool in FONT_TOOLS -> SizeControl.FONT_SIZE
        tool in WIDTH_TOOLS -> SizeControl.STROKE_WIDTH
        else -> SizeControl.NONE
    }

    fun sizeControl(annotations: List<Annotation>): SizeControl {
        if (annotations.isEmpty()) return SizeControl.NONE
        val textTypes = setOf(AnnotationType.TEXT_BOX, AnnotationType.STICKY_NOTE, AnnotationType.STAMP)
        return when {
            annotations.all { it.type in textTypes } -> SizeControl.FONT_SIZE
            annotations.all { it.style.brush == dev.pumpkinlabs.pulp.core.common.model.BrushKind.TEXT } -> SizeControl.FONT_SIZE
            annotations.all { it.type == AnnotationType.HIGHLIGHT_TEXT || it.type == AnnotationType.IMAGE || it.type == AnnotationType.SIGNATURE } -> SizeControl.NONE
            annotations.any { it.type in textTypes } -> SizeControl.NONE
            else -> SizeControl.STROKE_WIDTH
        }
    }

    /** Can the width/font slider affect this annotation type at all? */
    fun isWidthEditable(a: Annotation): Boolean =
        a.type != AnnotationType.HIGHLIGHT_TEXT && a.type != AnnotationType.IMAGE &&
            a.type != AnnotationType.SIGNATURE && a.type != AnnotationType.STAMP

    fun isFontEditable(a: Annotation): Boolean =
        a.type == AnnotationType.TEXT_BOX || a.type == AnnotationType.STICKY_NOTE || a.type == AnnotationType.STAMP

    /** Keeps a drawing tool's style predictable and inside the tool's supported ranges. */
    fun clampForTool(tool: Tool, style: AnnotationStyle): AnnotationStyle {
        val wRange = widthRange(tool)
        val fRange = fontRange(tool)
        val base = style.normalized()
        return base.copy(
            widthPt = base.widthPt.coerceIn(wRange.start, wRange.endInclusive),
            fontSizePt = base.fontSizePt.coerceIn(fRange.start, fRange.endInclusive),
        )
    }

    /** Clamps an edit to an existing annotation without changing its brush/type. */
    fun clampForAnnotation(a: Annotation, updated: AnnotationStyle): AnnotationStyle {
        val base = updated.normalized()
        val width = if (isWidthEditable(a)) base.widthPt else a.style.widthPt
        val font = if (isFontEditable(a)) base.fontSizePt else a.style.fontSizePt
        return base.copy(widthPt = width, fontSizePt = font)
    }

    /** Current value shown by the primary size slider. */
    fun primarySize(style: AnnotationStyle, control: SizeControl): Float = when (control) {
        SizeControl.STROKE_WIDTH -> style.widthPt
        SizeControl.FONT_SIZE -> style.fontSizePt
        SizeControl.NONE -> style.widthPt
    }

    fun applyPrimarySize(style: AnnotationStyle, control: SizeControl, value: Float, tool: Tool? = null, annotation: Annotation? = null): AnnotationStyle {
        val updated = when (control) {
            SizeControl.STROKE_WIDTH -> {
                val range = when {
                    annotation != null -> 0.25f..144f
                    tool != null -> widthRange(tool)
                    else -> 0.25f..144f
                }
                style.copy(widthPt = value.coerceIn(range.start, range.endInclusive))
            }
            SizeControl.FONT_SIZE -> {
                val range = when {
                    annotation != null -> 6f..72f
                    tool != null -> fontRange(tool)
                    else -> 6f..48f
                }
                style.copy(fontSizePt = value.coerceIn(range.start, range.endInclusive))
            }
            SizeControl.NONE -> style
        }.normalized()
        return when {
            annotation != null -> clampForAnnotation(annotation, updated)
            tool != null -> clampForTool(tool, updated)
            else -> updated
        }
    }

    /** Sensible quick presets for the primary size control. */
    fun sizePresets(tool: Tool?, control: SizeControl, annotation: Annotation? = null): List<Float> = when (control) {
        SizeControl.NONE -> emptyList()
        SizeControl.FONT_SIZE -> when {
            annotation?.type == AnnotationType.STAMP -> listOf(10f, 14f, 18f, 24f)
            annotation != null -> listOf(9f, 12f, 16f, 22f)
            tool == Tool.STICKY_NOTE -> listOf(9f, 11f, 14f, 18f)
            tool == Tool.STAMP -> listOf(10f, 14f, 18f, 24f)
            else -> listOf(9f, 12f, 16f, 22f)
        }
        SizeControl.STROKE_WIDTH -> when {
            annotation != null -> when (annotation.type) {
                AnnotationType.HIGHLIGHT_TEXT -> emptyList()
                else -> listOf(1f, 2.5f, 4f, 8f)
            }
            tool == Tool.FINE_PEN -> listOf(0.5f, 0.9f, 1.4f, 2.2f)
            tool == Tool.BRUSH -> listOf(4f, 9f, 16f, 28f)
            tool == Tool.MARKER -> listOf(6f, 12f, 18f, 26f)
            tool == Tool.HIGHLIGHTER || tool == Tool.HIGHLIGHTER_FREEFORM || tool == Tool.HIGHLIGHTER_TEXT -> listOf(8f, 14f, 20f, 30f)
            tool == Tool.SPRAY -> listOf(10f, 18f, 28f, 44f)
            tool == Tool.CALLIGRAPHY_PEN -> listOf(1.5f, 2.5f, 4f, 6f)
            tool == Tool.SOFT_BRUSH -> listOf(8f, 16f, 28f, 45f)
            tool == Tool.CHISEL_MARKER -> listOf(8f, 16f, 26f, 40f)
            tool == Tool.CHARCOAL -> listOf(2f, 4f, 7f, 12f)
            tool == Tool.PASTEL_HIGHLIGHTER -> listOf(10f, 16f, 24f, 36f)
            tool == Tool.ERASER_STROKE -> listOf(8f, 16f, 26f, 40f)
            tool == Tool.ERASER_PIXEL -> listOf(4f, 8f, 14f, 22f)
            tool != null && tool.isShape -> listOf(1f, 2f, 3.5f, 6f)
            else -> listOf(1f, 2.2f, 3.5f, 6f)
        }
    }

    fun resolveStyle(
        tool: Tool,
        storedStyles: Map<String, AnnotationStyle>,
        reader: ReaderPreferences,
    ): AnnotationStyle {
        val base = storedStyles[tool.name] ?: AnnotationPresets.defaultStyle(tool).let {
            it.copy(
                smoothing = if (tool.isDrawingStroke) reader.smoothing else it.smoothing,
                pressureEnabled = it.pressureEnabled && reader.pressureSensitivity,
            )
        }
        return clampForTool(tool, base)
    }

    /** Tools that should appear in the compact quick bar of the annotation dock. */
    val QUICK_TOOLS: List<Tool> = listOf(
        Tool.BALLPOINT,
        Tool.CALLIGRAPHY_PEN,
        Tool.SOFT_BRUSH,
        Tool.CHISEL_MARKER,
        Tool.HIGHLIGHTER,
        Tool.PASTEL_HIGHLIGHTER,
        Tool.ERASER_STROKE,
        Tool.RECTANGLE,
        Tool.ARROW,
        Tool.LINE,
        Tool.PENCIL,
    )

    val TOOL_GROUPS: List<Pair<String, List<Tool>>> = listOf(
        "Pens" to listOf(
            Tool.BALLPOINT, Tool.FINE_PEN, Tool.INK_PEN, Tool.CALLIGRAPHY_PEN, Tool.PENCIL,
        ),
        "Art brushes" to listOf(
            Tool.BRUSH, Tool.SOFT_BRUSH, Tool.CHISEL_MARKER, Tool.MARKER, Tool.CHARCOAL,
        ),
        "Highlighters" to listOf(
            Tool.HIGHLIGHTER, Tool.HIGHLIGHTER_TEXT, Tool.PASTEL_HIGHLIGHTER,
            Tool.HIGHLIGHTER_FREEFORM, Tool.SPRAY,
        ),
        "Erasers" to listOf(Tool.ERASER_STROKE, Tool.ERASER_PIXEL),
        "Shapes" to listOf(
            Tool.LINE, Tool.ARROW, Tool.RULER, Tool.RECTANGLE, Tool.ROUNDED_RECTANGLE,
            Tool.CIRCLE, Tool.ELLIPSE, Tool.TRIANGLE, Tool.POLYGON, Tool.FREEFORM_SHAPE,
        ),
        "Insert" to listOf(Tool.STICKY_NOTE, Tool.TEXT_BOX, Tool.IMAGE, Tool.SIGNATURE, Tool.STAMP),
        "Present" to listOf(Tool.LASER_POINTER),
    )
}

/**
 * Pure mode/tool reducer used by the reader ViewModel. Keeps tool selection and per-tool styles
 * independent from transient gesture state and guarantees a reliable exit/re-entry path.
 */
data class ToolSessionState(
    val mode: AnnotationMode = AnnotationMode.READING,
    val activeTool: Tool? = null,
    val lastDrawingTool: Tool = Tool.BALLPOINT,
    val styles: Map<String, AnnotationStyle> = emptyMap(),
    val recentColors: List<Long> = emptyList(),
    val favoriteColors: List<Long> = AnnotationPresets.favoriteColors,
    val polygonActive: Boolean = false,
) {
    fun styleFor(tool: Tool, reader: ReaderPreferences = ReaderPreferences()): AnnotationStyle =
        ToolStylePolicy.resolveStyle(tool, styles, reader)

    val activeStyle: AnnotationStyle
        get() = activeTool?.let { ToolStylePolicy.resolveStyle(it, styles, ReaderPreferences()) } ?: AnnotationPresets.defaultStyle(Tool.BALLPOINT)
}

object ToolSessionReducer {

    fun selectTool(
        state: ToolSessionState,
        tool: Tool,
        reader: ReaderPreferences,
        extraStyles: Map<String, AnnotationStyle> = emptyMap(),
    ): ToolSessionState {
        val merged = state.styles + extraStyles
        val style = ToolStylePolicy.resolveStyle(tool, merged, reader)
        return state.copy(
            mode = AnnotationMode.DRAWING,
            activeTool = tool,
            lastDrawingTool = tool,
            styles = merged + (tool.name to style),
            polygonActive = if (tool == Tool.POLYGON) state.polygonActive else false,
        )
    }

    fun enterDrawingMode(state: ToolSessionState, reader: ReaderPreferences): ToolSessionState {
        val tool = state.lastDrawingTool.takeIf { it != Tool.HIGHLIGHTER_TEXT } ?: Tool.BALLPOINT
        return selectTool(state.copy(polygonActive = false), tool, reader)
    }

    fun setReadingMode(state: ToolSessionState): ToolSessionState = state.copy(
        mode = AnnotationMode.READING,
        activeTool = null,
        lastDrawingTool = state.activeTool ?: state.lastDrawingTool,
        polygonActive = false,
    )

    fun setSelectionMode(state: ToolSessionState): ToolSessionState = state.copy(
        mode = AnnotationMode.SELECTION,
        activeTool = null,
        lastDrawingTool = state.activeTool ?: state.lastDrawingTool,
        polygonActive = false,
    )

    fun setPresentationMode(state: ToolSessionState): ToolSessionState = state.copy(
        mode = AnnotationMode.PRESENTATION,
        activeTool = null,
        lastDrawingTool = state.activeTool ?: state.lastDrawingTool,
        polygonActive = false,
    )

    fun updateActiveStyle(
        state: ToolSessionState,
        transform: (AnnotationStyle) -> AnnotationStyle,
        reader: ReaderPreferences,
    ): ToolSessionState {
        val tool = state.activeTool ?: state.lastDrawingTool
        val current = ToolStylePolicy.resolveStyle(tool, state.styles, reader)
        val updated = ToolStylePolicy.clampForTool(tool, transform(current))
            .let { it.copy(colorArgb = ColorPalette.opaque(it.colorArgb)) }
        val recent = (listOf(updated.colorArgb) + state.recentColors.map { ColorPalette.opaque(it) }.filter { it != updated.colorArgb })
            .distinct().take(16)
        return state.copy(styles = state.styles + (tool.name to updated), recentColors = recent)
    }

    fun setColor(
        state: ToolSessionState,
        colorArgb: Long,
        reader: ReaderPreferences,
    ): ToolSessionState = updateActiveStyle(state, { it.copy(colorArgb = colorArgb) }, reader)

    fun toggleFavoriteColor(state: ToolSessionState, colorArgb: Long): ToolSessionState {
        val safe = ColorPalette.opaque(colorArgb)
        val favorites = state.favoriteColors.map { ColorPalette.opaque(it) }.distinct()
        val next = if (safe in favorites) favorites - safe else (favorites + safe).take(24)
        return state.copy(favoriteColors = if (next.isEmpty()) AnnotationPresets.favoriteColors else next)
    }
}
