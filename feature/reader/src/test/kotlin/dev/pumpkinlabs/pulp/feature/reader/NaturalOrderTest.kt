package dev.pumpkinlabs.pulp.feature.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NaturalOrderTest {
    @Test
    fun numericRunsCompareAsNumbers() {
        val names = listOf("page-10.png", "page-2.png", "page-1.png", "page-21.png")
        val sorted = names.sortedWith { a, b -> compareNatural(a, b) }
        assertEquals(listOf("page-1.png", "page-2.png", "page-10.png", "page-21.png"), sorted)
    }

    @Test
    fun leadingZerosAndCaseAreIgnored() {
        assertEquals(0, compareNatural("Page-02.PNG", "page-2.png"))
        assertTrue(compareNatural("chapter 2", "chapter 10") < 0)
        assertTrue(compareNatural("a", "b") < 0)
        assertTrue(compareNatural("z10", "z9") > 0)
    }

    @Test
    fun shorterPrefixSortsFirst() {
        assertTrue(compareNatural("page", "page-1.png") < 0)
        assertEquals(0, compareNatural("same", "same"))
    }
}
