package dev.pumpkinlabs.pulp.core.common.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TextSearchTest {

    @Test
    fun persianYehKafAndAlefVariantsAreFolded() {
        val text = "کتابِ فارسی يكي از آثار مهم است"
        val matches = TextSearchNormalizer.findAll(text, "کتاب فارسی یکی")
        assertEquals(1, matches.size)
        assertEquals("کتابِ فارسی يكي", text.substring(matches[0].start, matches[0].end))
    }

    @Test
    fun diacriticsTatweelAndHalfSpacesAreIgnored() {
        val text = "می‌خواهم بروم\nبه خانه"
        val n = TextSearchNormalizer.normalize(text)
        assertEquals("می خواهم بروم به خانه", n.normalized)
        val m = TextSearchNormalizer.findAll(text, "خواهم بروم به")
        assertEquals(1, m.size)
        assertEquals("خواهم بروم", text.substring(m[0].start, m[0].end).take(10))
    }

    @Test
    fun sourceOffsetsMapBackToOriginalWithCombiningMarks() {
        val text = "abc مُحَمَّد def"
        val matches = TextSearchNormalizer.findAll(text, "محمد")
        assertEquals(1, matches.size)
        assertEquals("مُحَمَّد", text.substring(matches[0].start, matches[0].end))
        assertTrue(matches[0].normalizedStart < matches[0].normalizedEnd)
    }

    @Test
    fun crossLineBreakSearchWorks() {
        val text = "The quick brown\nfox jumps over the lazy dog"
        val m = TextSearchNormalizer.findAll(text, "brown fox")
        assertEquals(1, m.size)
        assertTrue(text.substring(m[0].start, m[0].end).startsWith("brown"))
    }

    @Test
    fun caseInsensitiveAndLimitWork() {
        val text = "Pulp pulp PULP pUlP"
        assertEquals(4, TextSearchNormalizer.findAll(text, "Pulp").size)
        assertEquals(2, TextSearchNormalizer.findAll(text, "pulp", limit = 2).size)
        assertTrue(TextSearchNormalizer.findAll(text, "   ").isEmpty())
        assertEquals(0, TextSearchNormalizer.findAll(text, "xyz").size)
    }

    @Test
    fun compatibilityFormsExpandAndKeepMapping() {
        val text = "ﷲ ﻻ test"
        val n = TextSearchNormalizer.normalize(text)
        assertFalse(n.normalized.isBlank())
        assertEquals(n.normalized.length, n.sourceIndex.size)
        assertEquals(n.normalized.length, n.sourceEnd.size)
        assertTrue(n.sourceIndex.all { it in n.original.indices || n.original.isEmpty() })
    }

    @Test
    fun snippetStaysBoundedAndMarksTruncation() {
        val text = "a".repeat(200) + "needle" + "b".repeat(200)
        val match = TextSearchNormalizer.findAll(text, "needle").single()
        val snippet = TextSearchNormalizer.snippet(text, match, radius = 10)
        assertTrue(snippet.contains("needle"))
        assertTrue(snippet.startsWith("…"))
        assertTrue(snippet.endsWith("…"))
        assertTrue(snippet.length <= 2 + 10 + 6 + 10)
    }

    @Test
    fun normalizationHandlesEmptyAndWhitespaceInput() {
        val n = TextSearchNormalizer.normalize("   \n\t")
        assertEquals("", n.normalized)
        assertTrue(n.sourceIndex.isEmpty())
        assertTrue(TextSearchNormalizer.findAll("", "x").isEmpty())
    }
}
