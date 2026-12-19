package dev.pumpkinlabs.pulp.core.common.annotation

import dev.pumpkinlabs.pulp.core.common.model.Annotation
import dev.pumpkinlabs.pulp.core.common.model.AnnotationPresets
import dev.pumpkinlabs.pulp.core.common.model.AnnotationStyle
import dev.pumpkinlabs.pulp.core.common.model.AnnotationType
import dev.pumpkinlabs.pulp.core.common.model.BrushKind
import dev.pumpkinlabs.pulp.core.common.model.Tool
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ColorPaletteTest {

    @Test
    fun opaqueNormalizationRemovesAlphaWithoutChangingRgb() {
        assertEquals(0xFF123456L, ColorPalette.opaque(0x00123456L))
        assertEquals(0xFF123456L, ColorPalette.opaque(0x7F123456L))
        assertEquals(0xFF000000L, ColorPalette.opaque(0x00000000L))
        assertEquals(0xFFFFFFFFL, ColorPalette.opaque(-1L))
    }

    @Test
    fun composeRgbClampsChannels() {
        assertEquals(0xFFFF0000L, ColorPalette.composeRgb(300, -5, 0))
        assertEquals(0xFF00FF00L, ColorPalette.composeRgb(0, 255, 0))
        assertEquals(0xFF0000FFL, ColorPalette.composeRgb(0, 0, 255))
        assertEquals(0xFF0A141EL, ColorPalette.composeRgb(10, 20, 30))
    }

    @Test
    fun palettesAreOpaqueAndHaveNoDuplicates() {
        for (palette in listOf(ColorPalette.penColors, ColorPalette.highlighterColors)) {
            assertTrue(palette.size >= 12)
            val opaque = palette.map { ColorPalette.opaque(it.argb) }
            assertEquals(opaque.size, opaque.distinct().size)
            assertTrue(opaque.all { (it shr 24) and 0xFF == 0xFFL })
            assertTrue(palette.all { it.name.isNotBlank() })
        }
        val favorites = ColorPalette.curatedFavorites
        assertEquals(favorites.size, favorites.distinct().size)
        assertTrue(favorites.all { it == ColorPalette.opaque(it) })
    }

    @Test
    fun autoColorPicksNextUnusedAndCycles() {
        val palette = ColorPalette.penColors
        val first = ColorPalette.nextAutoColor(palette, emptyList())
        assertEquals(palette.first().argb, first)
        val second = ColorPalette.nextAutoColor(palette, listOf(first, palette[1].argb))
        assertEquals(palette[2].argb, second)
        // Already-used colors with alpha are matched by their opaque RGB.
        val withAlpha = ColorPalette.nextAutoColor(palette, listOf(first or 0x7F000000))
        assertTrue(withAlpha != first)
        // Fully used palette still returns an opaque color.
        val allUsed = palette.map { it.argb }
        val fallback = ColorPalette.nextAutoColor(palette, allUsed)
        assertEquals(fallback, ColorPalette.opaque(fallback))
        assertTrue(palette.any { it.argb == fallback })
    }

    @Test
    fun highlightersUseHighlighterPalette() {
        for (tool in listOf(Tool.HIGHLIGHTER, Tool.HIGHLIGHTER_FREEFORM, Tool.HIGHLIGHTER_TEXT, Tool.PASTEL_HIGHLIGHTER)) {
            assertTrue(tool.name, ColorPalette.isHighlighterTool(tool))
            assertEquals(ColorPalette.highlighterColors, ColorPalette.paletteFor(tool))
        }
        for (tool in listOf(Tool.BALLPOINT, Tool.CALLIGRAPHY_PEN, Tool.SOFT_BRUSH, Tool.CHISEL_MARKER, Tool.CHARCOAL, null)) {
            assertFalse(tool?.name.orEmpty(), ColorPalette.isHighlighterTool(tool))
            assertEquals(ColorPalette.penColors, ColorPalette.paletteFor(tool))
        }
    }

    @Test
    fun annotationSelectionChoosesMatchingPalette() {
        val highlight = annotation(AnnotationType.HIGHLIGHT_TEXT, BrushKind.HIGHLIGHTER)
        assertEquals(ColorPalette.highlighterColors, ColorPalette.paletteForAnnotations(listOf(highlight)))
        val shaded = annotation(AnnotationType.HIGHLIGHT_FREEFORM, BrushKind.HIGHLIGHTER)
        assertEquals(ColorPalette.highlighterColors, ColorPalette.paletteForAnnotations(listOf(highlight, shaded)))
        val ink = annotation(AnnotationType.INK, BrushKind.BALLPOINT)
        assertEquals(ColorPalette.penColors, ColorPalette.paletteForAnnotations(listOf(highlight, ink)))
    }

    @Test
    fun curatedFavoritesCoverInkAndHighlighterAccents() {
        val palette = (ColorPalette.penColors + ColorPalette.highlighterColors).map { it.argb }.toSet()
        assertTrue(AnnotationPresets.favoriteColors.all { it in palette })
        assertTrue(AnnotationPresets.favoriteColors.any { it in ColorPalette.highlighterColors.map { c -> c.argb } })
    }

    @Test
    fun newBrushToolsHaveSafeDefaultsAndMapping() {
        val newTools = listOf(
            Tool.CALLIGRAPHY_PEN to AnnotationType.INK,
            Tool.SOFT_BRUSH to AnnotationType.INK,
            Tool.CHISEL_MARKER to AnnotationType.INK,
            Tool.CHARCOAL to AnnotationType.INK,
            Tool.PASTEL_HIGHLIGHTER to AnnotationType.HIGHLIGHT_FREEFORM,
        )
        for ((tool, type) in newTools) {
            val style = AnnotationPresets.defaultStyle(tool)
            assertEquals(tool.name, type, AnnotationPresets.typeFor(tool))
            assertEquals(tool.name, ColorPalette.opaque(style.colorArgb), style.colorArgb)
            assertTrue(tool.name, tool.isDrawingStroke)
        }
    }

    private fun annotation(type: AnnotationType, brush: BrushKind) = Annotation(
        id = "a",
        documentId = "d",
        pageIndex = 0,
        type = type,
        style = AnnotationStyle(colorArgb = 0xFF1A1A1A, brush = brush),
    )
}
