package dev.pumpkinlabs.pulp.core.common

import org.apache.pdfbox.Loader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Sanity-checks the committed synthetic corpus with an independent PDF parser (PDFBox 3 JVM). */
class CorpusValidityTest {
    private val dir = File("../../testing/corpus/generated")

    @Test
    fun syntheticCorpusFixturesParseWithExpectedPageCounts() {
        assertTrue("Corpus not generated: ${dir.absolutePath}", dir.isDirectory)
        val expected = mapOf(
            "text-simple.pdf" to 1,
            "text-multipage.pdf" to 6,
            "rotated-mixed.pdf" to 4,
            "plain-image-only.pdf" to 2,
            "large-300-pages.pdf" to 300,
            "unusual-large-page.pdf" to 1,
        )
        for ((name, pages) in expected) {
            val file = File(dir, name)
            assertTrue("Missing fixture $name", file.exists())
            Loader.loadPDF(file).use { doc ->
                assertEquals("Page count for $name", pages, doc.numberOfPages)
            }
        }
    }

    @Test
    fun multipageFixtureHasOutlineAndLinks() {
        Loader.loadPDF(File(dir, "text-multipage.pdf")).use { doc ->
            assertTrue(doc.documentCatalog.documentOutline != null)
            val links = doc.getPage(0).annotations.filter { it.subtype == "Link" }
            assertTrue("Expected link annotations", links.isNotEmpty())
        }
    }

    @Test
    fun malformedFixturesFailToParse() {
        for (name in listOf("empty.pdf", "malformed.pdf", "truncated.pdf")) {
            val file = File(dir, name)
            assertTrue("Missing fixture $name", file.exists())
            val parsed = runCatching { Loader.loadPDF(file).use { it.numberOfPages } }
            val rejected = parsed.isFailure || parsed.getOrNull() == 0
            assertTrue("Expected $name to be rejected or have no readable pages, got $parsed", rejected)
        }
    }
}
