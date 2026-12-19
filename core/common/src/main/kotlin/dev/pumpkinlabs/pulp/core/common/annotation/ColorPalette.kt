package dev.pumpkinlabs.pulp.core.common.annotation

import dev.pumpkinlabs.pulp.core.common.model.Annotation
import dev.pumpkinlabs.pulp.core.common.model.AnnotationType
import dev.pumpkinlabs.pulp.core.common.model.Tool

/** A named, opaque ARGB color shown in the ink and highlighter palettes. */
data class NamedColor(val name: String, val argb: Long)

/**
 * Curated, colour-safe palettes for the annotation studio.
 *
 * UI controls keep the base colour opaque and express translucency through
 * [dev.pumpkinlabs.pulp.core.common.model.AnnotationStyle.alpha]. This avoids the old ambiguity
 * where an alpha channel in the base colour multiplied with the style opacity slider and made
 * custom colors look unexpectedly faint or different between the swatch and the rendered stroke.
 */
object ColorPalette {
    const val OPAQUE_MASK: Long = 0xFF000000L
    const val RGB_MASK: Long = 0x00FFFFFFL

    /** Forces a color to opaque ARGB; opacity is controlled separately by the style slider. */
    fun opaque(argb: Long): Long = OPAQUE_MASK or (argb and RGB_MASK)

    fun red(argb: Long): Int = ((argb shr 16) and 0xFFL).toInt()
    fun green(argb: Long): Int = ((argb shr 8) and 0xFFL).toInt()
    fun blue(argb: Long): Int = (argb and 0xFFL).toInt()

    fun composeRgb(r: Int, g: Int, b: Int): Long =
        OPAQUE_MASK or
            ((r.coerceIn(0, 255).toLong() shl 16)) or
            ((g.coerceIn(0, 255).toLong() shl 8)) or
            b.coerceIn(0, 255).toLong()

    /** Rich, readable pen and ink palette for light PDF pages. */
    val penColors: List<NamedColor> = listOf(
        NamedColor("Ink black", 0xFF1A1A1A),
        NamedColor("Charcoal", 0xFF3F4650),
        NamedColor("Slate", 0xFF64748B),
        NamedColor("Midnight navy", 0xFF1E3A8A),
        NamedColor("Royal blue", 0xFF2563EB),
        NamedColor("Sky blue", 0xFF0284C7),
        NamedColor("Teal", 0xFF0F766E),
        NamedColor("Emerald", 0xFF059669),
        NamedColor("Forest green", 0xFF166534),
        NamedColor("Olive", 0xFF4D7C0F),
        NamedColor("Lime", 0xFF65A30D),
        NamedColor("Amber", 0xFFD97706),
        NamedColor("Pumpkin", 0xFFD96B1F),
        NamedColor("Tangerine", 0xFFEA580C),
        NamedColor("Coral red", 0xFFDC2626),
        NamedColor("Crimson", 0xFF991B1B),
        NamedColor("Rose", 0xFFE11D48),
        NamedColor("Magenta", 0xFFC026D3),
        NamedColor("Plum", 0xFF7E22CE),
        NamedColor("Violet", 0xFF6D28D9),
        NamedColor("Indigo", 0xFF4338CA),
        NamedColor("Cocoa", 0xFF7C4A21),
        NamedColor("Warm gray", 0xFF78716C),
    )

    /** Vivid highlighter bases; [AnnotationStyle.alpha] supplies the translucent wash. */
    val highlighterColors: List<NamedColor> = listOf(
        NamedColor("Classic yellow", 0xFFFFD43B),
        NamedColor("Lemon", 0xFFFDE047),
        NamedColor("Lime", 0xFFA3E635),
        NamedColor("Mint", 0xFF34D399),
        NamedColor("Aqua", 0xFF22D3EE),
        NamedColor("Sky", 0xFF60A5FA),
        NamedColor("Periwinkle", 0xFF818CF8),
        NamedColor("Lavender", 0xFFC084FC),
        NamedColor("Blush pink", 0xFFF472B6),
        NamedColor("Peach", 0xFFFB923C),
        NamedColor("Coral", 0xFFF87171),
        NamedColor("Rose", 0xFFFB7185),
    )

    /** Default favorites for new installs (includes both ink and highlighter accents). */
    val curatedFavorites: List<Long> = listOf(
        0xFF1A1A1A,
        0xFFD96B1F,
        0xFFDC2626,
        0xFF2563EB,
        0xFF059669,
        0xFFEA580C,
        0xFF7E22CE,
        0xFF0F766E,
        0xFFFFD43B,
        0xFFF472B6,
        0xFF34D399,
        0xFF60A5FA,
    )

    fun isHighlighterTool(tool: Tool?): Boolean = when (tool) {
        Tool.HIGHLIGHTER, Tool.HIGHLIGHTER_TEXT, Tool.HIGHLIGHTER_FREEFORM, Tool.PASTEL_HIGHLIGHTER -> true
        else -> false
    }

    fun paletteFor(tool: Tool?): List<NamedColor> =
        if (isHighlighterTool(tool)) highlighterColors else penColors

    fun paletteForAnnotations(annotations: List<Annotation>): List<NamedColor> {
        val meaningful = annotations.filter { it.type != AnnotationType.IMAGE && it.type != AnnotationType.SIGNATURE }
        if (meaningful.isNotEmpty() && meaningful.all {
                it.type == AnnotationType.HIGHLIGHT_TEXT || it.type == AnnotationType.HIGHLIGHT_FREEFORM
            }
        ) {
            return highlighterColors
        }
        return penColors
    }

    /**
     * Returns the first palette color not already used in [used], falling back to cycling by the
     * number of used colors. Always returns an opaque color.
     */
    fun nextAutoColor(palette: List<NamedColor>, used: Collection<Long>): Long {
        if (palette.isEmpty()) return 0xFF1A1A1A
        val usedOpaque = used.mapTo(HashSet()) { opaque(it) }
        palette.firstOrNull { opaque(it.argb) !in usedOpaque }?.let { return opaque(it.argb) }
        return opaque(palette[usedOpaque.size.mod(palette.size)].argb)
    }
}
