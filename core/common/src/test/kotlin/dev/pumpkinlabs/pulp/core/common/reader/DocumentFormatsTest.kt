package dev.pumpkinlabs.pulp.core.common.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DocumentFormatsTest {

    @Test
    fun detectsPdfFromExtensionMimeAndMagic() {
        assertEquals(ImportFormat.PDF, DocumentFormats.detect("book.pdf", null))
        assertEquals(ImportFormat.PDF, DocumentFormats.detect("book", "application/pdf"))
        assertEquals(ImportFormat.PDF, DocumentFormats.detect("book.bin", "application/octet-stream", "%PDF-1.7".toByteArray()))
    }

    @Test
    fun detectsTextAndMarkdown() {
        assertEquals(ImportFormat.MARKDOWN, DocumentFormats.detect("notes.md", "text/plain"))
        assertEquals(ImportFormat.MARKDOWN, DocumentFormats.detect("readme.markdown", null))
        assertEquals(ImportFormat.TEXT, DocumentFormats.detect("notes.txt", "application/octet-stream"))
        assertEquals(ImportFormat.TEXT, DocumentFormats.detect("notes", "text/plain"))
        assertEquals(ImportFormat.TEXT, DocumentFormats.detect("data.bin", null, "hello world, plain text".toByteArray()))
    }

    @Test
    fun detectsImagesFromMimeExtensionAndMagic() {
        assertEquals(ImportFormat.IMAGE, DocumentFormats.detect("photo.jpg", "application/octet-stream"))
        assertEquals(ImportFormat.IMAGE, DocumentFormats.detect("scan", "image/png"))
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        assertEquals(ImportFormat.IMAGE, DocumentFormats.detect("unknown", null, png))
        val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())
        assertEquals(ImportFormat.IMAGE, DocumentFormats.detect("unknown", null, jpeg))
    }

    @Test
    fun detectsComicArchivesAndRejectsOtherBinaryData() {
        assertEquals(ImportFormat.COMIC_ARCHIVE, DocumentFormats.detect("comic.cbz", null))
        assertEquals(ImportFormat.COMIC_ARCHIVE, DocumentFormats.detect("comic", "application/vnd.comicbook+zip"))
        assertEquals(ImportFormat.COMIC_ARCHIVE, DocumentFormats.detect("comic.zip", null))
        val zip = byteArrayOf(0x50, 0x4B, 0x03, 0x04)
        assertEquals(ImportFormat.COMIC_ARCHIVE, DocumentFormats.detect("download", "application/octet-stream", zip))
        val binary = byteArrayOf(0, 1, 2, 3, 4, 5, 6, 7)
        assertEquals(ImportFormat.UNSUPPORTED, DocumentFormats.detect("file.bin", "application/octet-stream", binary))
        assertEquals(ImportFormat.DOCX, DocumentFormats.detect("file.docx", null))
        assertEquals(ImportFormat.DOCX, DocumentFormats.detect("book.docx", null, zip))
        assertEquals(ImportFormat.EPUB, DocumentFormats.detect("book.epub", "application/epub+zip", zip))
        assertEquals(ImportFormat.UNSUPPORTED, DocumentFormats.detect("sheet.xlsx", null, zip))
        assertEquals(ImportFormat.UNSUPPORTED, DocumentFormats.detect("slides.pptx", null, zip))
        assertEquals(ImportFormat.HTML, DocumentFormats.detect("page.html", null))
        assertEquals(ImportFormat.HTML, DocumentFormats.detect("page", "text/html"))
    }

    @Test
    fun mimeBadgeAndTitleHelpers() {
        assertEquals("application/pdf", DocumentFormats.mimeFor(ImportFormat.PDF, "text/plain"))
        assertEquals("text/markdown", DocumentFormats.mimeFor(ImportFormat.MARKDOWN, null))
        assertEquals("text/html", DocumentFormats.mimeFor(ImportFormat.HTML, null))
        assertEquals("application/epub+zip", DocumentFormats.mimeFor(ImportFormat.EPUB, null))
        assertEquals("application/vnd.openxmlformats-officedocument.wordprocessingml.document", DocumentFormats.mimeFor(ImportFormat.DOCX, null))
        assertEquals("image/jpeg", DocumentFormats.mimeFor(ImportFormat.IMAGE, "image/jpeg; charset=binary"))
        assertEquals("image/*", DocumentFormats.mimeFor(ImportFormat.IMAGE, "text/plain"))
        assertEquals("application/vnd.comicbook+zip", DocumentFormats.mimeFor(ImportFormat.COMIC_ARCHIVE, null))

        assertNull(DocumentFormats.badgeLabel("application/pdf"))
        assertEquals("MD", DocumentFormats.badgeLabel("text/markdown"))
        assertEquals("TXT", DocumentFormats.badgeLabel("text/plain"))
        assertEquals("IMG", DocumentFormats.badgeLabel("image/webp"))
        assertEquals("CBZ", DocumentFormats.badgeLabel("application/vnd.comicbook+zip"))
        assertEquals("HTML", DocumentFormats.badgeLabel("text/html"))
        assertEquals("EPUB", DocumentFormats.badgeLabel("application/epub+zip"))
        assertEquals("DOCX", DocumentFormats.badgeLabel("application/vnd.openxmlformats-officedocument.wordprocessingml.document"))

        assertEquals("My notes", DocumentFormats.titleFromFileName("folder/My   notes.md"))
        assertEquals("Untitled document", DocumentFormats.titleFromFileName("   "))
        assertEquals("book", DocumentFormats.titleFromFileName("book.pdf"))
    }

    @Test
    fun markdownBlocksParseStudyNotes() {
        val markdown = """
            # Physics

            ## Forces

            A **force** is a push or pull with [units](https://example.com).

            - Mass
            - Acceleration

            > Inertia keeps things moving.

            ```
            F = m * a
            ```

            1. Measure mass
            2. Multiply
        """.trimIndent()
        val blocks = TextDocumentBlocks.fromMarkdown(markdown)
        assertEquals(TextBlockKind.TITLE, blocks[0].kind)
        assertEquals("Physics", blocks[0].text)
        assertEquals(TextBlockKind.HEADING, blocks[1].kind)
        assertTrue(blocks.any { it.kind == TextBlockKind.BODY && it.text == "A force is a push or pull with units." })
        assertTrue(blocks.any { it.kind == TextBlockKind.BULLET && it.text == "Mass" })
        assertTrue(blocks.any { it.kind == TextBlockKind.QUOTE && it.text == "Inertia keeps things moving." })
        assertTrue(blocks.any { it.kind == TextBlockKind.CODE && it.text == "F = m * a" })
        assertTrue(blocks.any { it.kind == TextBlockKind.BULLET && it.text == "Measure mass" })
    }

    @Test
    fun plainTextAndRtlDetection() {
        val taskBlocks = TextDocumentBlocks.fromMarkdown("- [x] Read chapter\n- [ ] Solve problems\n\n![diagram](file.png) caption")
        assertEquals("Read chapter", taskBlocks[0].text)
        assertEquals("Solve problems", taskBlocks[1].text)
        assertEquals("diagram caption", taskBlocks[2].text)

        val blocks = TextDocumentBlocks.fromPlainText("Line one\nline two\n\nSecond paragraph")
        assertEquals(2, blocks.size)
        assertEquals(TextBlockKind.BODY, blocks[0].kind)
        assertEquals("Line one\nline two", blocks[0].text)

        assertTrue(TextDocumentBlocks.isRtlDominant("سلام دنیا"))
        assertFalse(TextDocumentBlocks.isRtlDominant("Hello world"))
        assertFalse(TextDocumentBlocks.isRtlDominant("12345"))
        assertTrue(TextDocumentBlocks.fromPlainText("   \n\n ").isEmpty())
    }
}
