package dev.pumpkinlabs.pulp.core.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReflowFormatsTest {
    @Test
    fun mimeAndFormatIdsRoundTrip() {
        val ids = listOf(
            "pdf", "epub", "fb2", "mobi", "html", "markdown", "rtf", "text",
            "docx", "odt", "xlsx", "ods", "csv", "tsv", "pptx", "odp",
            "jpg", "png", "webp", "gif", "bmp", "heic", "avif",
            "cbz", "cbr", "cb7", "cbt", "zip", "rar", "7z", "tar", "targz", "gzip",
            "mp3", "m4a", "ogg", "opus", "wav", "flac", "amr",
            "mp4", "mkv", "webm", "3gp", "mov", "srt", "vtt",
            "json", "xml", "yaml", "toml", "config", "log", "code",
        )
        for (id in ids) {
            val mime = ReflowFormats.mimeFor(id)
            assertEquals(id, ReflowFormats.formatIdFor(mime))
        }
    }

    @Test
    fun kindRoutesEachFormatFamilyToItsReader() {
        assertEquals(DocumentKind.PDF, ReflowFormats.kindFor("application/pdf"))
        assertEquals(DocumentKind.REFLOW, ReflowFormats.kindFor("application/epub+zip"))
        assertEquals(DocumentKind.REFLOW, ReflowFormats.kindFor(ReflowFormats.mimeFor("docx")))
        assertEquals(DocumentKind.REFLOW, ReflowFormats.kindFor(ReflowFormats.mimeFor("odt")))
        assertEquals(DocumentKind.SHEET, ReflowFormats.kindFor(ReflowFormats.mimeFor("xlsx")))
        assertEquals(DocumentKind.SHEET, ReflowFormats.kindFor(ReflowFormats.mimeFor("ods")))
        assertEquals(DocumentKind.SHEET, ReflowFormats.kindFor(ReflowFormats.mimeFor("csv")))
        assertEquals(DocumentKind.SHEET, ReflowFormats.kindFor(ReflowFormats.mimeFor("tsv")))
        assertEquals(DocumentKind.SLIDES, ReflowFormats.kindFor(ReflowFormats.mimeFor("pptx")))
        assertEquals(DocumentKind.SLIDES, ReflowFormats.kindFor(ReflowFormats.mimeFor("odp")))
        assertEquals(DocumentKind.IMAGE, ReflowFormats.kindFor(ReflowFormats.mimeFor("png")))
        assertEquals(DocumentKind.IMAGE, ReflowFormats.kindFor(ReflowFormats.mimeFor("gif")))
        assertEquals(DocumentKind.COMIC, ReflowFormats.kindFor(ReflowFormats.mimeFor("cbz")))
        assertEquals(DocumentKind.COMIC, ReflowFormats.kindFor(ReflowFormats.mimeFor("cbr")))
        assertEquals(DocumentKind.ARCHIVE, ReflowFormats.kindFor(ReflowFormats.mimeFor("zip")))
        assertEquals(DocumentKind.ARCHIVE, ReflowFormats.kindFor(ReflowFormats.mimeFor("7z")))
        assertEquals(DocumentKind.ARCHIVE, ReflowFormats.kindFor(ReflowFormats.mimeFor("targz")))
        assertEquals(DocumentKind.MEDIA, ReflowFormats.kindFor(ReflowFormats.mimeFor("mp3")))
        assertEquals(DocumentKind.MEDIA, ReflowFormats.kindFor(ReflowFormats.mimeFor("mp4")))
        assertEquals(DocumentKind.SUBTITLE, ReflowFormats.kindFor(ReflowFormats.mimeFor("srt")))
        assertEquals(DocumentKind.CODE, ReflowFormats.kindFor(ReflowFormats.mimeFor("json")))
        assertEquals(DocumentKind.CODE, ReflowFormats.kindFor(ReflowFormats.mimeFor("code")))
        assertTrue(ReflowFormats.isArchiveFormat("cbz"))
        assertTrue(ReflowFormats.isArchiveFormat("zip"))
        assertFalse(ReflowFormats.isArchiveFormat("png"))
    }

    @Test
    fun pdfIsNotReflow() {
        assertTrue(ReflowFormats.isPdf("application/pdf"))
        assertTrue(ReflowFormats.isPdf("Application/PDF; charset=binary"))
        assertFalse(ReflowFormats.isReflow("application/pdf"))
        assertTrue(ReflowFormats.isReflow("application/epub+zip"))
        assertTrue(ReflowFormats.isReflow("text/plain"))
    }

    @Test
    fun extensionMatchesFormat() {
        assertEquals("epub", ReflowFormats.extensionFor("epub", "bin"))
        assertEquals("md", ReflowFormats.extensionFor("markdown", "bin"))
        assertEquals("txt", ReflowFormats.extensionFor("text", "bin"))
        assertEquals("bin", ReflowFormats.extensionFor("unknown", ""))
    }

    @Test
    fun coverOnlyForDecodableImages() {
        assertEquals("png", ReflowFormats.coverExtensionFor("image/png"))
        assertEquals("jpg", ReflowFormats.coverExtensionFor("image/jpeg"))
        assertEquals("webp", ReflowFormats.coverExtensionFor("image/webp"))
        assertNull(ReflowFormats.coverExtensionFor("image/svg+xml"))
        assertNull(ReflowFormats.coverExtensionFor(null))
    }
}
