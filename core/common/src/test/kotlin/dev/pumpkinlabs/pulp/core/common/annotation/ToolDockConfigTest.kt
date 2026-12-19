package dev.pumpkinlabs.pulp.core.common.annotation

import dev.pumpkinlabs.pulp.core.common.model.Tool
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolDockConfigTest {
    @Test
    fun defaultsAreValidAllowedAndWithinLimit() {
        val defaults = ToolDockConfig.resolve(ToolDockConfig.DEFAULT_QUICK_TOOL_NAMES)
        assertEquals(ToolDockConfig.defaultQuickTools, defaults)
        assertTrue(defaults.isNotEmpty())
        assertTrue(defaults.size <= ToolDockConfig.MAX_QUICK_TOOLS)
        assertTrue(defaults.all { ToolDockConfig.isAllowed(it) })
        assertFalse(ToolDockConfig.isAllowed(Tool.IMAGE))
        assertFalse(ToolDockConfig.isAllowed(Tool.SIGNATURE))
        assertFalse(ToolDockConfig.isAllowed(Tool.LASER_POINTER))
    }

    @Test
    fun resolveDeduplicatesDropsUnknownAndCaps() {
        val names = listOf("BRUSH", "bogus", "IMAGE", "BRUSH", "ARROW", "HIGHLIGHTER")
        assertEquals(listOf(Tool.BRUSH, Tool.ARROW, Tool.HIGHLIGHTER), ToolDockConfig.resolve(names))
        val tooMany = ToolDockConfig.allowedTools.map { it.name } + listOf("BRUSH")
        assertEquals(ToolDockConfig.MAX_QUICK_TOOLS, ToolDockConfig.resolve(tooMany).size)
        // Explicitly empty is respected; corrupted non-empty input falls back to defaults.
        assertTrue(ToolDockConfig.resolve(emptyList()).isEmpty())
        assertEquals(ToolDockConfig.defaultQuickTools, ToolDockConfig.resolve(listOf("not-a-tool")))
    }

    @Test
    fun toggleAddsRemovesPreservesOrderAndRespectsLimit() {
        val start = listOf("BALLPOINT", "HIGHLIGHTER")
        assertEquals(listOf("BALLPOINT", "HIGHLIGHTER", "BRUSH"), ToolDockConfig.toggle(start, Tool.BRUSH))
        assertEquals(listOf("BALLPOINT"), ToolDockConfig.toggle(start, Tool.HIGHLIGHTER))
        // Not allowed tools do not change the list.
        assertEquals(start, ToolDockConfig.toggle(start, Tool.IMAGE))
        val full = ToolDockConfig.allowedTools.take(ToolDockConfig.MAX_QUICK_TOOLS).map { it.name }
        val extra = ToolDockConfig.allowedTools.first { it.name !in full }
        assertEquals(full, ToolDockConfig.toggle(full, extra))
    }
}
