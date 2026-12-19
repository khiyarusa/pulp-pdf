package dev.pumpkinlabs.pulp.core.common.annotation

import dev.pumpkinlabs.pulp.core.common.model.Tool

/**
 * User-configurable quick tools shown in the drawing dock. Tool names are stored as strings in
 * preferences (like every other tool preference) so adding/removing a tool never breaks saved data.
 */
object ToolDockConfig {
    const val MAX_QUICK_TOOLS = 12

    /** Tools that make sense as one-tap pins in the drawing dock. */
    val allowedTools: List<Tool> = Tool.values().filter {
        it != Tool.IMAGE && it != Tool.SIGNATURE && it != Tool.LASER_POINTER
    }

    val defaultQuickTools: List<Tool> = ToolStylePolicy.QUICK_TOOLS.take(MAX_QUICK_TOOLS)

    val DEFAULT_QUICK_TOOL_NAMES: List<String> = defaultQuickTools.map { it.name }

    fun isAllowed(tool: Tool): Boolean = tool in allowedTools

    /**
     * Resolves persisted names into a de-duplicated, ordered, capped tool list. Explicitly empty
     * input stays empty (the user may prefer only the "All tools" button); corrupted non-empty
     * input falls back to defaults so the dock never disappears unexpectedly.
     */
    fun resolve(names: List<String>): List<Tool> {
        val seen = LinkedHashSet<Tool>()
        for (name in names) {
            val tool = runCatching { Tool.valueOf(name) }.getOrNull() ?: continue
            if (!isAllowed(tool)) continue
            seen.add(tool)
            if (seen.size >= MAX_QUICK_TOOLS) break
        }
        if (names.isNotEmpty() && seen.isEmpty()) return defaultQuickTools
        return seen.toList()
    }

    /** Adds or removes [tool] while preserving the user's existing order and the maximum count. */
    fun toggle(names: List<String>, tool: Tool): List<String> {
        if (!isAllowed(tool)) return resolve(names).map { it.name }
        val current = resolve(names)
        val next = when {
            tool in current -> current - tool
            current.size >= MAX_QUICK_TOOLS -> current
            else -> current + tool
        }
        return next.map { it.name }
    }

    fun reset(): List<String> = DEFAULT_QUICK_TOOL_NAMES
}
