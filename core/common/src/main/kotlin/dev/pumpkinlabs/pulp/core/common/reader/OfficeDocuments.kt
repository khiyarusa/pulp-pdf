package dev.pumpkinlabs.pulp.core.common.reader

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.Locale
import java.util.zip.ZipInputStream

data class EpubContent(
    val title: String,
    val author: String,
    val blocks: List<TextBlock>,
)

/**
 * Offline text extraction for ZIP-based office/e-book containers (DOCX, EPUB). Pure JVM so the
 * parsing logic and safety caps are unit-tested with synthetic archives; no images or layout are
 * extracted, the converted PDF uses Pulp's clean readable text/heading layout.
 */
object OfficeArchiveReaders {
    private const val MAX_ENTRIES = 4_000
    private const val MAX_ENTRY_BYTES = 16 * 1024 * 1024
    private const val MAX_TOTAL_BYTES = 48 * 1024 * 1024

    internal fun readEntries(
        input: InputStream,
        keep: (String) -> Boolean,
        maxTotalBytes: Int = MAX_TOTAL_BYTES,
    ): Map<String, ByteArray> {
        val result = LinkedHashMap<String, ByteArray>()
        var total = 0L
        var entries = 0
        ZipInputStream(BufferedInputStream(input, 64 * 1024)).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                entries++
                if (entries > MAX_ENTRIES) throw IllegalArgumentException("Archive has too many entries to convert safely")
                val raw = entry.name.orEmpty()
                val normalized = normalizePath(raw)
                if (!entry.isDirectory && normalized.isNotEmpty() && !normalized.startsWith("__MACOSX/") && keep(normalized)) {
                    val bytes = readLimited(zip, MAX_ENTRY_BYTES)
                    total += bytes.size
                    if (total > maxTotalBytes) throw IllegalArgumentException("Document is too large to convert safely")
                    result[normalized] = bytes
                } else if (!entry.isDirectory) {
                    // Skipped entries (images, fonts, unrelated XML) are still decompressed by
                    // ZipInputStream to reach the next entry, so count them against the same
                    // global budget to reject decompression bombs quickly.
                    total += drainLimited(zip, maxTotalBytes - total)
                }
                zip.closeEntry()
                entry = zip.nextEntry
            }
        }
        return result
    }

    private fun drainLimited(input: InputStream, limit: Long): Long {
        val buffer = ByteArray(64 * 1024)
        var drained = 0L
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            drained += read
            if (drained > limit) throw IllegalArgumentException("Document is too large to convert safely")
        }
        return drained
    }

    private fun readLimited(input: InputStream, limit: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        var total = 0
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            total += read
            if (total > limit) throw IllegalArgumentException("An entry inside the document is too large to convert safely")
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    internal fun normalizePath(raw: String): String {
        val clean = raw.replace('\\', '/').removePrefix("/")
        val parts = ArrayList<String>()
        for (part in clean.split('/')) {
            when (part) {
                "", "." -> Unit
                ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.size - 1)
                else -> parts.add(part)
            }
        }
        return parts.joinToString("/")
    }

    internal fun resolvePath(baseFile: String, href: String): String {
        val withoutFragment = href.substringBefore('#').substringBefore('?')
        val decoded = runCatching {
            java.net.URLDecoder.decode(withoutFragment.replace("+", "%2B"), "UTF-8")
        }.getOrDefault(withoutFragment)
        if (decoded.startsWith("/")) return normalizePath(decoded)
        val dir = baseFile.substringBeforeLast('/', "")
        return normalizePath(if (dir.isEmpty()) decoded else "$dir/$decoded")
    }

    internal fun attr(tag: String, name: String): String? {
        val regex = Regex("""(?:^|\s)${Regex.escape(name)}\s*=\s*(?:"([^"]*)"|'([^']*)')""", RegexOption.IGNORE_CASE)
        val match = regex.find(tag) ?: return null
        return TextDocumentBlocks.decodeEntities(match.groups[1]?.value ?: match.groups[2]?.value.orEmpty())
    }

    internal fun stripTagsToText(value: String): String =
        TextDocumentBlocks.decodeEntities(value.replace(Regex("<[^>]*>"), " "))
            .replace(Regex("\\s+"), " ")
            .trim()
}

object DocxExtractor {
    fun extract(input: InputStream): List<TextBlock> {
        val entries = OfficeArchiveReaders.readEntries(input, keep = { path ->
            path.equals("word/document.xml", ignoreCase = true)
        })
        val documentXml = entries.entries.firstOrNull { it.key.equals("word/document.xml", ignoreCase = true) }
            ?.value
            ?.toString(Charsets.UTF_8)
            ?: throw IllegalArgumentException("This DOCX document has no readable word/document.xml")
        val blocks = TextDocumentBlocks.fromWordXml(documentXml)
        if (blocks.isEmpty()) throw IllegalArgumentException("No readable text found in the DOCX document")
        return blocks
    }
}

object EpubExtractor {
    private val htmlExtensions = setOf("xhtml", "html", "htm")
    private val htmlMediaTypes = setOf("application/xhtml+xml", "text/html")

    fun extract(input: InputStream): EpubContent {
        val entries = OfficeArchiveReaders.readEntries(input, keep = { path ->
            val lower = path.lowercase(Locale.ROOT)
            lower == "meta-inf/container.xml" || lower.endsWith(".opf") || lower.endsWith(".xml") ||
                htmlExtensions.any { lower.endsWith(".$it") }
        })
        val container = entries.entries.firstOrNull { it.key.equals("META-INF/container.xml", ignoreCase = true) }
            ?.value?.toString(Charsets.UTF_8)
        val rootPath = container?.let { xml ->
            Regex("<rootfile\\b[^>]*>", RegexOption.IGNORE_CASE).find(xml)
                ?.value
                ?.let { OfficeArchiveReaders.attr(it, "full-path") }
        }?.let(OfficeArchiveReaders::normalizePath)
        val opfPath = rootPath?.takeIf { it in entries }
            ?: entries.keys.firstOrNull { it.endsWith(".opf", ignoreCase = true) }
            ?: throw IllegalArgumentException("This EPUB is missing its package (.opf) file")
        val opf = entries[opfPath]?.toString(Charsets.UTF_8)
            ?: throw IllegalArgumentException("This EPUB package file could not be read")

        val title = Regex("<dc:title\\b[^>]*>([\\s\\S]*?)</dc:title>", RegexOption.IGNORE_CASE)
            .find(opf)?.groupValues?.get(1)?.let(OfficeArchiveReaders::stripTagsToText).orEmpty()
        val author = Regex("<dc:creator\\b[^>]*>([\\s\\S]*?)</dc:creator>", RegexOption.IGNORE_CASE)
            .find(opf)?.groupValues?.get(1)?.let(OfficeArchiveReaders::stripTagsToText).orEmpty()

        val manifest = HashMap<String, String>()
        for (item in Regex("<item\\b[^>]*>", RegexOption.IGNORE_CASE).findAll(opf)) {
            val tag = item.value
            val id = OfficeArchiveReaders.attr(tag, "id")?.takeIf { it.isNotBlank() } ?: continue
            val href = OfficeArchiveReaders.attr(tag, "href")?.takeIf { it.isNotBlank() } ?: continue
            val media = OfficeArchiveReaders.attr(tag, "media-type").orEmpty().lowercase(Locale.ROOT)
            val resolved = OfficeArchiveReaders.resolvePath(opfPath, href)
            val ext = resolved.substringAfterLast('.', "").lowercase(Locale.ROOT)
            if (media in htmlMediaTypes || ext in htmlExtensions) manifest[id] = resolved
        }

        val spinePaths = Regex("<itemref\\b[^>]*>", RegexOption.IGNORE_CASE).findAll(opf)
            .mapNotNull { item -> OfficeArchiveReaders.attr(item.value, "idref")?.let(manifest::get) }
            .toList()
        val ordered = spinePaths.ifEmpty { manifest.values.toList() }

        val blocks = ArrayList<TextBlock>()
        if (title.isNotBlank()) blocks.add(TextBlock(TextBlockKind.TITLE, title))
        for (path in ordered) {
            if (blocks.size >= MAX_BLOCKS) break
            val bytes = entries[path] ?: continue
            val html = bytes.toString(Charsets.UTF_8).removePrefix("\uFEFF")
            val chapter = TextDocumentBlocks.fromHtml(html)
            for (block in chapter) {
                if (blocks.size >= MAX_BLOCKS) break
                blocks.add(block)
            }
        }
        if (blocks.isEmpty() || (blocks.size == 1 && blocks[0].kind == TextBlockKind.TITLE && blocks[0].text == title)) {
            throw IllegalArgumentException("No readable text found in this EPUB")
        }
        return EpubContent(title = title.take(180).ifBlank { "EPUB document" }, author = author.take(200), blocks = blocks)
    }

    private const val MAX_BLOCKS = 50_000
}
