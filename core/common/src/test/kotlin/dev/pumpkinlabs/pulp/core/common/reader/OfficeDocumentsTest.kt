package dev.pumpkinlabs.pulp.core.common.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class OfficeDocumentsTest {
    private fun zip(entries: Map<String, String>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zos ->
            entries.forEach { (name, content) ->
                zos.putNextEntry(ZipEntry(name))
                zos.write(content.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
        }
        return out.toByteArray()
    }

    @Test
    fun htmlParserHandlesHeadingsParagraphsListsEntitiesAndIgnoresScripts() {
        val html = """
            <!doctype html><html><head><title>Ignored</title><style>p{color:red}</style></head>
            <body>
              <h1>Chapter &amp; One</h1>
              <p>Hello <b>world</b> &mdash; &#x645;&#x200C;&#x64A;.</p>
              <script>alert('bad')</script>
              <blockquote>Stay <i>curious</i>.</blockquote>
              <ul><li>First item</li><li>Second&nbsp;item</li></ul>
              <pre>line 1
line 2</pre>
              <p>Line<br/>break</p>
            </body></html>
        """.trimIndent()
        val blocks = TextDocumentBlocks.fromHtml(html)
        assertEquals(TextBlockKind.TITLE, blocks.first().kind)
        assertEquals("Chapter & One", blocks.first().text)
        assertTrue(blocks.none { it.text.contains("alert") || it.text.contains("color:red") })
        assertTrue(blocks.any { it.kind == TextBlockKind.BODY && it.text == "Hello world — م\u200Cي." })
        assertTrue(blocks.any { it.kind == TextBlockKind.QUOTE && it.text == "Stay curious." })
        assertTrue(blocks.any { it.kind == TextBlockKind.BULLET && it.text == "First item" })
        assertTrue(blocks.any { it.kind == TextBlockKind.BULLET && it.text == "Second item" })
        assertTrue(blocks.any { it.kind == TextBlockKind.CODE && it.text == "line 1\nline 2" })
        assertTrue(blocks.any { it.kind == TextBlockKind.BODY && it.text == "Line\nbreak" })
    }

    @Test
    fun wordXmlParserExtractsHeadingsListsBreaksAndEntities() {
        val xml = """
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body>
              <w:p><w:pPr><w:pStyle w:val="Title"/></w:pPr><w:r><w:t>Study Notes</w:t></w:r></w:p>
              <w:p><w:pPr><w:pStyle w:val="Heading1"/></w:pPr><w:r><w:t>Chapter 1</w:t></w:r></w:p>
              <w:p><w:r><w:t>Hello </w:t><w:rPr><w:b/></w:rPr></w:r><w:r><w:t>World &amp; Friends</w:t></w:r></w:p>
              <w:p><w:pPr><w:numPr><w:ilvl w:val="0"/></w:numPr></w:pPr><w:r><w:t>First point</w:t></w:r></w:p>
              <w:p><w:pPr><w:pStyle w:val="Heading2"/></w:pPr><w:r><w:t>Subheading</w:t></w:r></w:p>
              <w:p><w:r><w:t>Line one</w:t><w:br/><w:t>Line two</w:t></w:r></w:p>
              <w:p><w:r><w:t>   </w:t></w:r></w:p>
            </w:body></w:document>
        """.trimIndent()
        val blocks = TextDocumentBlocks.fromWordXml(xml)
        assertEquals(TextBlock(TextBlockKind.TITLE, "Study Notes"), blocks[0])
        assertEquals(TextBlock(TextBlockKind.HEADING, "Chapter 1"), blocks[1])
        assertEquals(TextBlock(TextBlockKind.BODY, "Hello World & Friends"), blocks[2])
        assertEquals(TextBlock(TextBlockKind.BULLET, "First point"), blocks[3])
        assertEquals(TextBlock(TextBlockKind.SUBHEADING, "Subheading"), blocks[4])
        assertEquals(TextBlock(TextBlockKind.BODY, "Line one\nLine two"), blocks[5])
        assertEquals(6, blocks.size)
    }

    @Test
    fun docxExtractorReadsDocumentXmlAndRejectsMissingContent() {
        val docx = zip(
            mapOf(
                "word/document.xml" to "<w:document><w:body><w:p><w:r><w:t>Imported DOCX text</w:t></w:r></w:p></w:body></w:document>",
                "word/styles.xml" to "<w:styles/>",
            ),
        )
        val blocks = DocxExtractor.extract(ByteArrayInputStream(docx))
        assertEquals(listOf(TextBlock(TextBlockKind.BODY, "Imported DOCX text")), blocks)

        val emptyZip = zip(mapOf("docProps/core.xml" to "<x/>"))
        try {
            DocxExtractor.extract(ByteArrayInputStream(emptyZip))
            throw AssertionError("Expected missing document.xml to be rejected")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message.orEmpty().contains("word/document.xml"))
        }
    }

    @Test
    fun epubExtractorFollowsContainerOpfAndSpineOrder() {
        val epub = zip(
            mapOf(
                "mimetype" to "application/epub+zip",
                "META-INF/container.xml" to "<container><rootfiles><rootfile full-path='OEBPS/content.opf' media-type='application/oebps-package+xml'/></rootfiles></container>",
                "OEBPS/content.opf" to """
                    <package><metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:title>My &amp; Book</dc:title><dc:creator>Jane Writer</dc:creator></metadata>
                    <manifest>
                      <item id="c2" href="text/ch2.xhtml" media-type="application/xhtml+xml"/>
                      <item id="c1" href="text/ch1.xhtml" media-type="application/xhtml+xml"/>
                      <item id="img" href="images/cover.jpg" media-type="image/jpeg"/>
                    </manifest>
                    <spine><itemref idref="c1"/><itemref idref="c2"/></spine></package>
                """.trimIndent(),
                "OEBPS/text/ch1.xhtml" to "<html><body><h1>First Chapter</h1><p>Alpha text.</p></body></html>",
                "OEBPS/text/ch2.xhtml" to "<html><body><h2>Second</h2><p>Beta text.</p></body></html>",
                "OEBPS/images/cover.jpg" to "not read",
            ),
        )
        val content = EpubExtractor.extract(ByteArrayInputStream(epub))
        assertEquals("My & Book", content.title)
        assertEquals("Jane Writer", content.author)
        assertEquals(TextBlock(TextBlockKind.TITLE, "My & Book"), content.blocks[0])
        assertEquals(TextBlock(TextBlockKind.TITLE, "First Chapter"), content.blocks[1])
        assertEquals(TextBlock(TextBlockKind.BODY, "Alpha text."), content.blocks[2])
        assertEquals(TextBlock(TextBlockKind.HEADING, "Second"), content.blocks[3])
        assertEquals(TextBlock(TextBlockKind.BODY, "Beta text."), content.blocks[4])

        val noText = zip(
            mapOf(
                "META-INF/container.xml" to "<container><rootfiles><rootfile full-path='book.opf'/></rootfiles></container>",
                "book.opf" to "<package><metadata><dc:title>Empty</dc:title></metadata><manifest><item id='a' href='a.xhtml' media-type='application/xhtml+xml'/></manifest><spine><itemref idref='a'/></spine></package>",
                "a.xhtml" to "<html><body>   </body></html>",
            ),
        )
        try {
            EpubExtractor.extract(ByteArrayInputStream(noText))
            throw AssertionError("Expected empty EPUB to be rejected")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message.orEmpty().contains("No readable text"))
        }
    }

    @Test
    fun officeReadersRejectOversizedArchivesAndBadPaths() {
        assertEquals("OEBPS/text/ch1.xhtml", OfficeArchiveReaders.resolvePath("OEBPS/content.opf", "text/./../text/ch1.xhtml#frag"))
        assertEquals("a/c.txt", OfficeArchiveReaders.normalizePath("/a/b/../c.txt"))
        val large = zip(mapOf("word/document.xml" to "x".repeat(5000)))
        try {
            OfficeArchiveReaders.readEntries(ByteArrayInputStream(large), { true }, maxTotalBytes = 1024)
            throw AssertionError("Expected total size cap")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message.orEmpty().contains("too large"))
        }
        // Skipped entries still count against the global uncompressed budget (zip-bomb guard).
        val skipped = zip(mapOf("images/cover.jpg" to "y".repeat(5000)))
        try {
            OfficeArchiveReaders.readEntries(ByteArrayInputStream(skipped), { false }, maxTotalBytes = 1024)
            throw AssertionError("Expected skipped-entry size cap")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message.orEmpty().contains("too large"))
        }
    }
}
