package dev.pumpkinlabs.pulp.core.common.search

import java.text.Normalizer

data class TextMatch(
    val start: Int,
    val end: Int,
    val normalizedStart: Int,
    val normalizedEnd: Int,
)

data class NormalizedText(
    val original: String,
    val normalized: String,
    /** For each normalized character, the index of the source character in [original]. */
    val sourceIndex: List<Int>,
    /** Exclusive end offset in [original] for each normalized character. */
    val sourceEnd: List<Int>,
) {
    fun originalRange(match: TextMatch): IntRange {
        if (normalized.isEmpty()) return IntRange.EMPTY
        val s = sourceIndex.getOrElse(match.normalizedStart.coerceIn(0, normalized.lastIndex)) { 0 }
        val e = sourceEnd.getOrElse(match.normalizedEnd.coerceIn(0, normalized.lastIndex)) { original.length }
        return s until e.coerceAtLeast(s)
    }
}

/**
 * Search normalization for Persian/Arabic and Latin text. Diacritics, tatweel and zero-width
 * joiners are ignored; Arabic/Persian letter variants are folded; whitespace (including line
 * breaks inside PDF text) collapses to a single space. Source offsets are preserved so a
 * normalized match can be mapped back to the PDFium character range.
 */
object TextSearchNormalizer {
    private val ZERO_WIDTH = setOf('\u200B', '\u200C', '\u200D', '\u200E', '\u200F', '\u202A', '\u202B', '\u202C', '\u202D', '\u202E', '\u2060', '\uFEFF')

    fun normalize(input: String): NormalizedText {
        val out = StringBuilder(input.length)
        val src = ArrayList<Int>(input.length)
        val srcEnd = ArrayList<Int>(input.length)
        var pendingSpace = false
        for (i in input.indices) {
            val original = input[i]
            if (original.isWhitespace() || ZERO_WIDTH.contains(original)) {
                if (out.isNotEmpty()) pendingSpace = true
                continue
            }
            if (isIgnorableMark(original)) continue
            // NFKC is applied per character so source offsets stay exact even for ligatures and
            // Arabic presentation forms (which expand to several letters).
            val compatibility = Normalizer.normalize(original.toString(), Normalizer.Form.NFKC)
            var emitted = false
            for (c in compatibility) {
                if (isIgnorableMark(c) || ZERO_WIDTH.contains(c) || c.isWhitespace()) continue
                val folded = fold(c)
                if (pendingSpace) {
                    out.append(' ')
                    src.add(i)
                    srcEnd.add(i + 1)
                    pendingSpace = false
                }
                out.append(folded)
                src.add(i)
                srcEnd.add(i + 1)
                emitted = true
            }
            if (!emitted) {
                // Ignorable compatibility character; do not introduce a space.
                continue
            }
        }
        return NormalizedText(input, out.toString(), src, srcEnd)
    }

    fun normalizeQuery(query: String): String = normalize(query).normalized

    private fun isIgnorableMark(c: Char): Boolean {
        val code = c.code
        return code in 0x064B..0x065F || code == 0x0670 || code == 0x0640 ||
            code in 0x06D6..0x06ED || code in 0x0610..0x061A || code == 0x065F
    }

    private fun fold(c: Char): Char {
        return when (c) {
            '\u0622', '\u0623', '\u0625', '\u0627', '\u0671', '\u0672', '\u0673' -> '\u0627' // alef variants
            '\u0649', '\u0626', '\u06CC', '\u064A' -> '\u06CC' // yeh variants (Persian yeh)
            '\u0643' -> '\u06A9' // kaf
            '\u0629', '\u06C0', '\u06D5' -> '\u0647' // heh
            '\u0624' -> '\u0648' // waw
            else -> c.lowercaseChar()
        }
    }

    fun findAll(text: String, query: String, limit: Int = 500): List<TextMatch> {
        if (limit <= 0) return emptyList()
        val q = normalizeQuery(query)
        if (q.isEmpty()) return emptyList()
        val nt = normalize(text)
        val hay = nt.normalized
        val result = ArrayList<TextMatch>()
        var from = 0
        while (result.size < limit) {
            val idx = hay.indexOf(q, from)
            if (idx < 0) break
            result.add(TextMatch(start = nt.sourceIndex[idx], end = nt.sourceEnd[idx + q.length - 1], normalizedStart = idx, normalizedEnd = idx + q.length))
            from = idx + q.length.coerceAtLeast(1)
        }
        return result
    }

    fun snippet(text: String, match: TextMatch, radius: Int = 48): String {
        val s = (match.start - radius).coerceAtLeast(0)
        val e = (match.end + radius).coerceAtMost(text.length)
        val prefix = if (s > 0) "…" else ""
        val suffix = if (e < text.length) "…" else ""
        return prefix + text.substring(s, e).replace(Regex("\\s+"), " ").trim() + suffix
    }
}
