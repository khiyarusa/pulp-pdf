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

    /** Parses HTML/XHTML chapter markup into structured blocks (scripts/styles/head stripped). */
    fun fromHtml(raw: String): List<TextBlock> {
        var html = normalize(raw)
        html = Regex("<!--[\\s\\S]*?-->").replace(html, " ")
        val nonContent = Regex("<(script|style|head|noscript|svg)\\b[^>]*>[\\s\\S]*?</\\1\\s*>", RegexOption.IGNORE_CASE)
        html = nonContent.replace(html, " ")
        html = Regex("<(?:!doctype|\\?xml)[^>]*>", RegexOption.IGNORE_CASE).replace(html, " ")

        val out = ArrayList<TextBlock>()
        val buffer = StringBuilder()
        var kind = TextBlockKind.BODY

        fun flush() {
            val cleaned = cleanHtmlText(buffer.toString(), kind)
            buffer.setLength(0)
            if (cleaned.isNotBlank() && out.size < MAX_BLOCKS) {
                out.add(TextBlock(kind, cleaned))
            }
            kind = TextBlockKind.BODY
        }

        var i = 0
        while (i < html.length && out.size < MAX_BLOCKS) {
            val lt = html.indexOf('<', i)
            if (lt < 0) {
                buffer.append(html, i, html.length)
                break
            }
            if (lt > i) buffer.append(html, i, lt)
            val gt = html.indexOf('>', lt + 1)
            if (gt < 0) {
                buffer.append(html, lt, html.length)
                break
            }
            val rawTag = html.substring(lt + 1, gt).trim()
            i = gt + 1
            if (rawTag.isEmpty() || rawTag.startsWith("!")) continue
            val closing = rawTag.startsWith("/")
            val tagName = if (closing) rawTag.substring(1).trim() else rawTag
            val name = tagName.substringBefore(' ').substringBefore('/').lowercase()
            when (name) {
                "br" -> buffer.append('\n')
                "hr" -> flush()
                "li" -> {
                    flush()
                    if (!closing) kind = TextBlockKind.BULLET
                }
                "blockquote" -> {
                    flush()
                    if (!closing) kind = TextBlockKind.QUOTE
                }
                "pre" -> {
                    flush()
                    if (!closing) kind = TextBlockKind.CODE
                }
                "h1", "h2", "h3", "h4", "h5", "h6" -> {
                    if (closing) {
                        flush()
                    } else {
                        flush()
                        kind = when (name) {
                            "h1" -> TextBlockKind.TITLE
                            "h2" -> TextBlockKind.HEADING
                            else -> TextBlockKind.SUBHEADING
                        }
                    }
                }
                "p", "div", "section", "article", "header", "footer", "main", "nav",
                "tr", "td", "th", "dt", "dd", "figcaption", "caption" -> {
                    if (closing) flush() else if (buffer.isNotEmpty()) flush()
                }
                else -> Unit
            }
        }
        flush()
        return out.take(MAX_BLOCKS)
    }

    /** Parses WordprocessingML (`word/document.xml`) into headings/body/list/quote blocks. */
    fun fromWordXml(raw: String): List<TextBlock> {
        val xml = normalize(raw)
        val out = ArrayList<TextBlock>()
        val paraRegex = Regex("<w:p(?:\\s[^>]*)?>([\\s\\S]*?)</w:p>")
        val styleRegex = Regex("<w:pStyle\\b[^>]*w:val=\"([^\"]*)\"")
        val tokenRegex = Regex("<w:t(?:\\s[^>]*)?>([\\s\\S]*?)</w:t>|<w:tab\\b[^>]*/?>|<w:br\\b[^>]*/?>|<w:cr\\b[^>]*/?>")
        for (m in paraRegex.findAll(xml)) {
            if (out.size >= MAX_BLOCKS) break
            val body = m.groupValues[1]
            val style = styleRegex.find(body)?.groupValues?.get(1).orEmpty().lowercase()
            val isList = body.contains("<w:numPr")
            val text = StringBuilder()
            for (token in tokenRegex.findAll(body)) {
                val value = token.value
                when {
                    value.startsWith("<w:tab") -> text.append(' ')
                    value.startsWith("<w:br") || value.startsWith("<w:cr") -> text.append('\n')
                    else -> text.append(decodeEntities(token.groupValues[1]))
                }
            }
            val cleaned = text.toString()
                .replace("\u0000", "")
                .lines()
                .joinToString("\n") { it.trim() }
                .trim()
            if (cleaned.isEmpty()) continue
            val kind = when {
                style.contains("title") -> TextBlockKind.TITLE
                style == "heading1" || style == "heading 1" -> TextBlockKind.HEADING
                style.startsWith("heading") || style.contains("subtitle") -> TextBlockKind.SUBHEADING
                style.contains("quote") -> TextBlockKind.QUOTE
                isList -> TextBlockKind.BULLET
                else -> TextBlockKind.BODY
            }
            out.add(TextBlock(kind, cleaned))
        }
        return out
    }

    private fun cleanHtmlText(raw: String, kind: TextBlockKind): String {
        val decoded = decodeEntities(raw).replace("\r\n", "\n").replace('\r', '\n')
        if (kind == TextBlockKind.CODE) return decoded.lines().joinToString("\n") { it.trimEnd() }.trim('\n')
        val lines = decoded.lines().map { line ->
            line.replace(Regex("[ \\t\\f\\u00A0]+"), " ").trim()
        }
        val joined = lines.joinToString("\n").replace(Regex("\\n{3,}"), "\n\n").trim()
        return if (kind == TextBlockKind.BULLET || kind == TextBlockKind.QUOTE) {
            joined.replace('\n', ' ').trim()
        } else joined
    }

    /** Decodes common named and numeric HTML/XML character entities. */
    fun decodeEntities(input: String): String {
        if ('&' !in input) return input
        val out = StringBuilder(input.length)
        var i = 0
        while (i < input.length) {
            val c = input[i]
            if (c == '&') {
                val semi = input.indexOf(';', i + 1)
                if (semi in (i + 2)..(i + 14)) {
                    val entity = input.substring(i + 1, semi)
                    val replacement: String? = when (entity.lowercase()) {
                        "amp" -> "&"
                        "lt" -> "<"
                        "gt" -> ">"
                        "quot" -> "\""
                        "apos" -> "'"
                        "nbsp" -> " "
                        "mdash" -> "—"
                        "ndash" -> "–"
                        "hellip" -> "…"
                        "rsquo" -> "’"
                        "lsquo" -> "‘"
                        "ldquo" -> "“"
                        "rdquo" -> "”"
                        "copy" -> "©"
                        "reg" -> "®"
                        "trade" -> "™"
                        "bull" -> "•"
                        "middot" -> "·"
                        else -> numericEntity(entity)
                    }
                    if (replacement != null) {
                        out.append(replacement)
                        i = semi + 1
                        continue
                    }
                }
            }
            out.append(c)
            i++
        }
        return out.toString()
    }

    private fun numericEntity(entity: String): String? {
        if (!entity.startsWith("#")) return null
        val value = try {
            if (entity.startsWith("#x") || entity.startsWith("#X")) {
                entity.substring(2).toIntOrNull(16)
            } else {
                entity.substring(1).toIntOrNull(10)
            }
        } catch (_: Exception) {
            null
        } ?: return null
        if (value <= 0 || value > 0x10FFFF) return null
        return try {
            String(Character.toChars(value))
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private const val MAX_BLOCKS = 50_000
}
