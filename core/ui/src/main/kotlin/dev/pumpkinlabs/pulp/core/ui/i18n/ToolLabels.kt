package dev.pumpkinlabs.pulp.core.ui.i18n

import androidx.compose.runtime.Composable
import dev.pumpkinlabs.pulp.core.common.model.Tool

/** Localized display name shared by reader docks, style sheet, tool picker and settings. */
@Composable
fun toolName(tool: Tool?): String = when (tool) {
    Tool.BALLPOINT -> str("Ballpoint")
    Tool.FINE_PEN -> str("Fine pen")
    Tool.PENCIL -> str("Pencil")
    Tool.INK_PEN -> str("Ink pen")
    Tool.BRUSH -> str("Brush")
    Tool.MARKER -> str("Marker")
    Tool.HIGHLIGHTER -> str("Highlighter")
    Tool.HIGHLIGHTER_TEXT -> str("Text highlight")
    Tool.HIGHLIGHTER_FREEFORM -> str("Free highlight")
    Tool.SPRAY -> str("Spray")
    Tool.CALLIGRAPHY_PEN -> str("Calligraphy pen")
    Tool.SOFT_BRUSH -> str("Soft brush")
    Tool.CHISEL_MARKER -> str("Chisel marker")
    Tool.CHARCOAL -> str("Charcoal")
    Tool.PASTEL_HIGHLIGHTER -> str("Pastel highlighter")
    Tool.ERASER_STROKE -> str("Stroke eraser")
    Tool.ERASER_PIXEL -> str("Pixel eraser")
    Tool.LINE -> str("Line")
    Tool.ARROW -> str("Arrow")
    Tool.RULER -> str("Ruler")
    Tool.RECTANGLE -> str("Rectangle")
    Tool.ROUNDED_RECTANGLE -> str("Rounded rectangle")
    Tool.CIRCLE -> str("Circle")
    Tool.ELLIPSE -> str("Ellipse")
    Tool.TRIANGLE -> str("Triangle")
    Tool.POLYGON -> str("Polygon")
    Tool.FREEFORM_SHAPE -> str("Freeform shape")
    Tool.STICKY_NOTE -> str("Sticky note")
    Tool.TEXT_BOX -> str("Text box")
    Tool.STAMP -> str("Stamp")
    Tool.LASER_POINTER -> str("Laser pointer")
    Tool.IMAGE -> str("Image")
    Tool.SIGNATURE -> str("Signature")
    null -> str("Style")
}
