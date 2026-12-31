package dev.pumpkinlabs.pulp.core.ui

import dev.pumpkinlabs.pulp.core.data.PageFilterName
import dev.pumpkinlabs.pulp.core.ui.components.PageFilters
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class PageFiltersTest {
    @Test
    fun normalFilterShouldBeIdentity() {
        assertArrayEquals(
            floatArrayOf(1f, 0f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 0f, 1f, 0f),
            PageFilters.matrix(PageFilterName.NORMAL),
            0.0001f,
        )
    }

    @Test
    fun everyFilterShouldBeTwentyFloatsAndDistinctFromNormal() {
        for (filter in PageFilterName.entries) {
            val matrix = PageFilters.matrix(filter)
            assertEquals(20, matrix.size)
            if (filter != PageFilterName.NORMAL) {
                assertEquals(false, matrix.contentEquals(PageFilters.matrix(PageFilterName.NORMAL)))
            }
        }
    }

    @Test
    fun interpolationShouldHitBothEndsAndMidpoint() {
        val from = PageFilters.matrix(PageFilterName.NORMAL)
        val to = PageFilters.matrix(PageFilterName.INVERT)
        assertArrayEquals(from, PageFilters.matrixFor(PageFilterName.NORMAL, PageFilterName.INVERT, 0f), 0.0001f)
        assertArrayEquals(to, PageFilters.matrixFor(PageFilterName.NORMAL, PageFilterName.INVERT, 1f), 0.0001f)
        val mid = PageFilters.matrixFor(PageFilterName.NORMAL, PageFilterName.INVERT, 0.5f)
        assertEquals(0f, mid[0], 0.0001f)
        assertEquals(127.5f, mid[4], 0.001f)
    }

    @Test
    fun interpolationShouldClampOutsideUnitRange() {
        assertArrayEquals(PageFilters.matrix(PageFilterName.SEPIA), PageFilters.matrixFor(PageFilterName.SEPIA, PageFilterName.INVERT, -2f), 0.0001f)
        assertArrayEquals(PageFilters.matrix(PageFilterName.INVERT), PageFilters.matrixFor(PageFilterName.SEPIA, PageFilterName.INVERT, 3f), 0.0001f)
    }

    @Test
    fun returnedMatrixShouldBeACopy() {
        val first = PageFilters.matrix(PageFilterName.SEPIA)
        first[0] = 99f
        assertEquals(0.393f, PageFilters.matrix(PageFilterName.SEPIA)[0], 0.0001f)
    }
}
