package dev.pumpkinlabs.pulp.core.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReflowFormatsTest {
    @Test
    fun mimeAndFormatIdsRoundTrip() {
        val ids = listOf("pdf", "epub", "fb2", "mobi", "html", "markdown", "rtf", "text")
        for (id in ids) {
            val mime = ReflowFormats.mimeFor(id)
            assertEquals(id, ReflowFormats.formatIdFor(mime))
        }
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
