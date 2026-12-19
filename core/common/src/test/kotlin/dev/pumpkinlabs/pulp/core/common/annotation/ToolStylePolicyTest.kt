package dev.pumpkinlabs.pulp.core.common.annotation

import dev.pumpkinlabs.pulp.core.common.model.AnnotationMode
import dev.pumpkinlabs.pulp.core.common.model.AnnotationPresets
import dev.pumpkinlabs.pulp.core.common.model.ReaderPreferences
import dev.pumpkinlabs.pulp.core.common.model.Tool
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolStylePolicyTest {
    private val reader = ReaderPreferences()

    @Test
    fun everyDrawingToolHasBoundedSizeRangeAndControl() {
        for (tool in Tool.values()) {
            val control = ToolStylePolicy.sizeControl(tool)
            val style = AnnotationPresets.defaultStyle(tool)
            val clamped = ToolStylePolicy.clampForTool(tool, style.copy(widthPt = 500f, fontSizePt = 500f))
            val widthRange = ToolStylePolicy.widthRange(tool)
            val fontRange = ToolStylePolicy.fontRange(tool)
            assertTrue("width for $tool", clamped.widthPt in widthRange.start..widthRange.endInclusive)
            assertTrue("font for $tool", clamped.fontSizePt in fontRange.start..fontRange.endInclusive)
            if (tool in ToolStylePolicy.FONT_TOOLS) assertEquals("font control for $tool", SizeControl.FONT_SIZE, control)
            else if (tool in ToolStylePolicy.WIDTH_TOOLS) assertEquals("width control for $tool", SizeControl.STROKE_WIDTH, control)
        }
    }

    @Test
    fun primarySizeAppliesOnlyToSupportedField() {
        val pen = AnnotationPresets.defaultStyle(Tool.BALLPOINT)
        val widthUpdated = ToolStylePolicy.applyPrimarySize(pen, SizeControl.STROKE_WIDTH, 6.5f, tool = Tool.BALLPOINT)
        assertEquals(6.5f, widthUpdated.widthPt, 0.001f)
        assertEquals(pen.fontSizePt, widthUpdated.fontSizePt, 0.001f)
        // Clamped to ballpoint max 16
        assertEquals(16f, ToolStylePolicy.applyPrimarySize(pen, SizeControl.STROKE_WIDTH, 99f, tool = Tool.BALLPOINT).widthPt, 0.001f)
        // Below minimum clamps to min
        assertEquals(0.5f, ToolStylePolicy.applyPrimarySize(pen, SizeControl.STROKE_WIDTH, 0.01f, tool = Tool.BALLPOINT).widthPt, 0.001f)

        val note = AnnotationPresets.defaultStyle(Tool.STICKY_NOTE)
        val fontUpdated = ToolStylePolicy.applyPrimarySize(note, SizeControl.FONT_SIZE, 18f, tool = Tool.STICKY_NOTE)
        assertEquals(18f, fontUpdated.fontSizePt, 0.001f)
        assertEquals(note.widthPt, fontUpdated.widthPt, 0.001f)
    }

    @Test
    fun eachToolKeepsIndependentStyleAcrossSwitchingAndReentry() {
        var state = ToolSessionState()
        state = ToolSessionReducer.enterDrawingMode(state, reader)
        assertEquals(AnnotationMode.DRAWING, state.mode)
        assertEquals(Tool.BALLPOINT, state.activeTool)

        state = ToolSessionReducer.updateActiveStyle(state, { it.copy(widthPt = 5.5f, colorArgb = 0xFF112233) }, reader)
        state = ToolSessionReducer.selectTool(state, Tool.BRUSH, reader)
        state = ToolSessionReducer.updateActiveStyle(state, { it.copy(widthPt = 22f, colorArgb = 0xFFAA0000) }, reader)

        // Ballpoint style survived the brush edit.
        val ballpoint = ToolStylePolicy.resolveStyle(Tool.BALLPOINT, state.styles, reader)
        val brush = ToolStylePolicy.resolveStyle(Tool.BRUSH, state.styles, reader)
        assertEquals(5.5f, ballpoint.widthPt, 0.001f)
        assertEquals(0xFF112233, ballpoint.colorArgb)
        assertEquals(22f, brush.widthPt, 0.001f)
        assertEquals(0xFFAA0000, brush.colorArgb)

        // Exit and re-enter restores the last drawing tool and its style, not the default ballpoint.
        state = ToolSessionReducer.setReadingMode(state)
        assertEquals(AnnotationMode.READING, state.mode)
        assertNull(state.activeTool)
        state = ToolSessionReducer.enterDrawingMode(state, reader)
        assertEquals(Tool.BRUSH, state.activeTool)
        assertEquals(22f, state.styleFor(Tool.BRUSH, reader).widthPt, 0.001f)

        // Changing tool does not mutate another tool's stored style.
        state = ToolSessionReducer.selectTool(state, Tool.BALLPOINT, reader)
        assertEquals(5.5f, state.styleFor(Tool.BALLPOINT, reader).widthPt, 0.001f)
        assertEquals(22f, state.styleFor(Tool.BRUSH, reader).widthPt, 0.001f)
    }

    @Test
    fun selectionModePersistsLastDrawingToolAndClearsPolygon() {
        var state = ToolSessionReducer.selectTool(ToolSessionState(), Tool.POLYGON, reader)
        state = state.copy(polygonActive = true)
        state = ToolSessionReducer.setSelectionMode(state)
        assertFalse(state.polygonActive)
        assertEquals(Tool.POLYGON, state.lastDrawingTool)
        state = ToolSessionReducer.enterDrawingMode(state, reader)
        assertEquals(Tool.POLYGON, state.activeTool)
    }

    @Test
    fun colorChangesUpdateRecentColorsAndFavorites() {
        var state = ToolSessionState()
        val c = 0xFF123456
        state = ToolSessionReducer.setColor(state, c, reader)
        assertEquals(c, state.styles[Tool.BALLPOINT.name]!!.colorArgb)
        assertEquals(c, state.recentColors.first())
        val count = state.favoriteColors.size
        state = ToolSessionReducer.toggleFavoriteColor(state, c)
        assertEquals(count + 1, state.favoriteColors.size)
        state = ToolSessionReducer.toggleFavoriteColor(state, c)
        assertEquals(count, state.favoriteColors.size)
        state = ToolSessionReducer.setColor(state, 0xFF654321, reader)
        assertNotEquals(c, state.recentColors.first())
    }

    @Test
    fun selectionStylePolicyDoesNotPretendUnsupportedControlsWork() {
        assertEquals(SizeControl.STROKE_WIDTH, ToolStylePolicy.sizeControl(listOf(inkAnnotation())))
        assertEquals(SizeControl.NONE, ToolStylePolicy.sizeControl(listOf(highlightAnnotation(), imageAnnotation())))
        val stamp = dev.pumpkinlabs.pulp.core.common.model.Annotation(
            id = "s", documentId = "d", pageIndex = 0,
            type = dev.pumpkinlabs.pulp.core.common.model.AnnotationType.STAMP,
            style = AnnotationPresets.defaultStyle(Tool.STAMP),
            points = listOf(dev.pumpkinlabs.pulp.core.common.model.StrokePoint(1f, 2f), dev.pumpkinlabs.pulp.core.common.model.StrokePoint(40f, 50f)),
        )
        assertEquals(SizeControl.FONT_SIZE, ToolStylePolicy.sizeControl(listOf(stamp)))
        assertEquals(SizeControl.NONE, ToolStylePolicy.sizeControl(listOf(stamp, inkAnnotation())))
        val stampEdited = ToolStylePolicy.clampForAnnotation(stamp, stamp.style.copy(fontSizePt = 22f, widthPt = 50f))
        assertEquals(22f, stampEdited.fontSizePt, 0.001f)
        assertEquals(stamp.style.widthPt, stampEdited.widthPt, 0.001f)
        val highlight = highlightAnnotation()
        val edited = ToolStylePolicy.clampForAnnotation(highlight, highlight.style.copy(widthPt = 20f))
        assertEquals(highlight.style.widthPt, edited.widthPt, 0.001f)
    }

    private fun inkAnnotation() = dev.pumpkinlabs.pulp.core.common.model.Annotation(
        id = "i", documentId = "d", pageIndex = 0,
        type = dev.pumpkinlabs.pulp.core.common.model.AnnotationType.INK,
        style = AnnotationPresets.defaultStyle(Tool.BALLPOINT),
        points = listOf(dev.pumpkinlabs.pulp.core.common.model.StrokePoint(1f, 2f), dev.pumpkinlabs.pulp.core.common.model.StrokePoint(4f, 5f)),
    )

    private fun highlightAnnotation() = dev.pumpkinlabs.pulp.core.common.model.Annotation(
        id = "h", documentId = "d", pageIndex = 0,
        type = dev.pumpkinlabs.pulp.core.common.model.AnnotationType.HIGHLIGHT_TEXT,
        style = AnnotationPresets.defaultStyle(Tool.HIGHLIGHTER_TEXT),
        rects = listOf(dev.pumpkinlabs.pulp.core.common.model.PageBox(1f, 2f, 30f, 12f)),
    )

    private fun imageAnnotation() = dev.pumpkinlabs.pulp.core.common.model.Annotation(
        id = "im", documentId = "d", pageIndex = 0,
        type = dev.pumpkinlabs.pulp.core.common.model.AnnotationType.IMAGE,
        style = AnnotationPresets.defaultStyle(Tool.IMAGE),
        points = listOf(dev.pumpkinlabs.pulp.core.common.model.StrokePoint(1f, 2f), dev.pumpkinlabs.pulp.core.common.model.StrokePoint(40f, 50f)),
    )
}
