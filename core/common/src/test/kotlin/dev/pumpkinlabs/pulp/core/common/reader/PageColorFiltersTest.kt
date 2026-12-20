package dev.pumpkinlabs.pulp.core.common.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PageColorFiltersTest {
    @Test
    fun normalizesUnknownFiltersToNone() {
        assertNull(PageColorFilters.matrixFor("NONE"))
        assertNull(PageColorFilters.matrixFor("bogus"))
        assertNull(PageColorFilters.matrixFor(null))
        assertEquals("NONE", PageColorFilters.normalize("bogus"))
        assertEquals("NIGHT", PageColorFilters.normalize("night"))
        assertEquals(20, PageColorFilters.matrixFor("NIGHT")!!.size)
        for (option in PageColorFilters.options) {
            if (option != PageColorFilters.NONE) assertNotNull(PageColorFilters.matrixFor(option))
        }
    }

    @Test
    fun nightFilterTurnsWhiteDarkAndBlackLight() {
        val paper = PageColorFilters.applyRgb("NIGHT", 255, 255, 255)
        assertTrue(paper.first < 40 && paper.second < 40 && paper.third < 40)
        val ink = PageColorFilters.applyRgb("NIGHT", 0, 0, 0)
        assertTrue(ink.first > 180 && ink.second > 180 && ink.third > 180)
        assertTrue(ink.first >= paper.first)
    }

    @Test
    fun invertGrayscaleAndSepiaProduceExpectedShapes() {
        assertEquals(Triple(0, 0, 0), PageColorFilters.applyRgb("INVERT", 255, 255, 255))
        assertEquals(Triple(255, 255, 255), PageColorFilters.applyRgb("INVERT", 0, 0, 0))
        val gray = PageColorFilters.applyRgb("GRAYSCALE", 200, 100, 50)
        assertEquals(gray.first, gray.second)
        assertEquals(gray.second, gray.third)
        val sepia = PageColorFilters.applyRgb("SEPIA", 128, 128, 128)
        assertTrue(sepia.first >= sepia.second && sepia.second >= sepia.third)
    }
}
