package dev.pumpkinlabs.pulp.core.common.reader

enum class TextBlockKind { TITLE, HEADING, SUBHEADING, BODY, BULLET, QUOTE, CODE }

data class TextBlock(val kind: TextBlockKind, val text: String)

/**
 * Pure text/Markdown block parser shared by the importer and host tests. It intentionally keeps a
 * small, predictable subset of Markdown so converted study notes stay clean and readable offline.
 */
object TextDocumentBlocks {
    private val numberedBullet = Regex("^\\s*\\d+[.)]\\s+(.+)$")
    private val bullet = Regex("^\\s*[-*+]\\s+(.+)$")
    private val inlineImage = Regex("!\\[([^\\]]*)]\\([^)]*\\)")
    private val inlineLink = Regex("\\[([^\\]]+)]\\(([^)]+)\\)")
    private val emphasis = Regex("(\\*\\*|__|~~)(.*?)\\1")
    private val inlineCode = Regex("`([^`]*)`")
    private val taskMarker = Regex("^\\[[ xX]]\\s+")

    fun fromPlainText(raw: String): List<TextBlock> {
        val text = normalize(raw)
        if (text.isBlank()) return emptyList()
        val out = ArrayList<TextBlock>()
        val paragraph = ArrayList<String>()
        fun flushParagraph() {
            if (paragraph.isNotEmpty()) {
                out.add(TextBlock(TextBlockKind.BODY, paragraph.joinToString("\n")))
                paragraph.clear()
            }
        }
        for (line in text.lines()) {
            if (line.isBlank()) {
                flushParagraph()
            } else {
                paragraph.add(line)
            }
        }
        flushParagraph()
        return out.take(MAX_BLOCKS)
    }

    fun fromMarkdown(raw: String): List<TextBlock> {
        val text = normalize(raw)
        if (text.isBlank()) return emptyList()
        val out = ArrayList<TextBlock>()
        val paragraph = ArrayList<String>()
        val code = ArrayList<String>()
        var inCode = false

        fun flushParagraph() {
            if (paragraph.isNotEmpty()) {
                out.add(TextBlock(TextBlockKind.BODY, cleanInline(paragraph.joinToString(" "))))
                paragraph.clear()
            }
        }
        fun flushCode() {
            if (code.isNotEmpty()) {
                out.add(TextBlock(TextBlockKind.CODE, code.joinToString("\n")))
                code.clear()
            }
            inCode = false
        }

        for (line in text.lines()) {
            val trimmed = line.trim()
            if (trimmed.startsWith("```") || trimmed.startsWith("~~~")) {
                if (inCode) flushCode() else {
                    flushParagraph()
                    inCode = true
                }
                continue
            }
            if (inCode) {
                code.add(line)
                continue
            }
            if (trimmed.isEmpty()) {
                flushParagraph()
                continue
            }
            val heading = Regex("^(#{1,4})\\s+(.+)$").find(trimmed)
            if (heading != null) {
                flushParagraph()
                val kind = when (heading.groupValues[1].length) {
                    1 -> TextBlockKind.TITLE
                    2 -> TextBlockKind.HEADING
                    else -> TextBlockKind.SUBHEADING
                }
                out.add(TextBlock(kind, cleanInline(heading.groupValues[2])))
                continue
            }
            if (trimmed.startsWith(">")) {
                flushParagraph()
                out.add(TextBlock(TextBlockKind.QUOTE, cleanInline(trimmed.trimStart('>', ' '))))
                continue
            }
            val bulletMatch = bullet.matchEntire(line) ?: numberedBullet.matchEntire(line)
            if (bulletMatch != null) {
                flushParagraph()
                out.add(TextBlock(TextBlockKind.BULLET, cleanInline(bulletMatch.groupValues[1])))
                continue
            }
            if (trimmed.all { it == '-' || it == '*' || it == '_' || it == ' ' } && trimmed.length >= 3) {
                flushParagraph()
                continue
            }
            paragraph.add(trimmed)
        }
        if (inCode) flushCode()
        flushParagraph()
        return out.take(MAX_BLOCKS)
    }

    /** True when Persian/Arabic/Hebrew letters dominate or start the text. */
    fun isRtlDominant(text: String): Boolean {
        var rtl = 0
        var ltr = 0
        var firstStrong: Boolean? = null
        for (ch in text) {
            if (ch.isWhitespace() || ch.isDigit() || ch in ".,;:!?()[]{}<>\"'«»-_/\\|+*=@#%&") continue
            val code = ch.code
            val isRtlChar = (code in 0x0590..0x08FF) || (code in 0xFB1D..0xFDFF) || (code in 0xFE70..0xFEFF)
            val isLtrChar = ch.isLetter() && !isRtlChar
            if (isRtlChar) {
                rtl++
                if (firstStrong == null) firstStrong = true
            } else if (isLtrChar) {
                ltr++
                if (firstStrong == null) firstStrong = false
            }
        }
        if (rtl == 0) return false
        if (rtl + ltr == 0) return firstStrong ?: false
        return if (rtl * 3 >= (rtl + ltr)) true else firstStrong ?: false
    }

    private fun cleanInline(input: String): String {
        var s = inlineImage.replace(input, "$1")
        s = inlineLink.replace(s, "$1")
        s = inlineCode.replace(s) { it.groupValues[1] }
        s = emphasis.replace(s) { it.groupValues[2] }
        s = s.replace(Regex("(?<!\\*)\\*(?!\\*)([^*]+)\\*(?!\\*)"), "$1")
        s = s.replace(Regex("(?<!_)_(?!_)([^_]+)_(?!_)"), "$1")
        s = taskMarker.replace(s, "")
        return s.trim()
    }

    private fun normalize(raw: String): String =
        raw.replace("\uFEFF", "").replace("\r\n", "\n").replace('\r', '\n').replace("\u0000", "")

    private const val MAX_BLOCKS = 50_000
}
