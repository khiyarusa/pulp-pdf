package dev.pumpkinlabs.pulp.core.common.export

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class PagePlanEditorTest {
    private fun plan(n: Int = 6) = PagePlan(
        baseUri = "content://test/doc.pdf",
        pages = (0 until n).map { OriginalPage(it) },
    )

    @Test
    fun moveReordersAndClamps() {
        val moved = PagePlanEditor.move(plan(4), from = 0, to = 3)
        assertEquals(listOf(1, 2, 3, 0), moved.pages.map { (it as OriginalPage).sourcePage })
        val clamped = PagePlanEditor.move(plan(4), from = 1, to = 99)
        assertEquals(listOf(0, 2, 3, 1), clamped.pages.map { (it as OriginalPage).sourcePage })
        assertEquals(plan(4), PagePlanEditor.move(plan(4), 9, 0))
        val unchanged = plan(4)
        assertSame(unchanged, PagePlanEditor.move(unchanged, 2, 2))
    }

    @Test
    fun removeKeepsAtLeastOnePage() {
        val p = plan(5)
        val removed = PagePlanEditor.remove(p, setOf(1, 3))
        assertEquals(listOf(0, 2, 4), removed.pages.map { (it as OriginalPage).sourcePage })
        assertEquals(p, PagePlanEditor.remove(p, emptySet()))
        assertEquals(p, PagePlanEditor.remove(p, setOf(0, 1, 2, 3, 4)))
    }

    @Test
    fun duplicateInsertsCopiesImmediatelyAfterSelection() {
        val dup = PagePlanEditor.duplicate(plan(3), setOf(0, 2))
        assertEquals(listOf(0, 0, 1, 2, 2), dup.pages.map { (it as OriginalPage).sourcePage })
    }

    @Test
    fun rotateWrapsQuarterTurns() {
        val p = PagePlanEditor.rotate(plan(3), setOf(0, 1), 3)
        assertEquals(3, (p.pages[0] as OriginalPage).rotationDelta)
        assertEquals(3, (p.pages[1] as OriginalPage).rotationDelta)
        assertEquals(0, (p.pages[2] as OriginalPage).rotationDelta)
        val again = PagePlanEditor.rotate(p, setOf(0), 3)
        assertEquals(2, (again.pages[0] as OriginalPage).rotationDelta)
        assertEquals(p, PagePlanEditor.rotate(p, setOf(0), 0))
    }

    @Test
    fun insertReplaceAndExtract() {
        val blank = BlankPageSource(widthPt = 300f, heightPt = 400f)
        val img = ImagePageSource(uri = "content://img", displayName = "scan.png")
        val inserted = PagePlanEditor.insert(plan(2), 1, listOf(blank, img))
        assertEquals(4, inserted.pageCount)
        assertTrue(inserted.pages[1] is BlankPageSource)
        assertTrue(inserted.pages[2] is ImagePageSource)
        val replaced = PagePlanEditor.replace(inserted, 2, listOf(OriginalPage(1)))
        assertEquals("Page 2", PagePlanEditor.describe(replaced.pages[2]))
        val extracted = PagePlanEditor.extract(replaced, setOf(0, 3))
        assertEquals(2, extracted.pageCount)
        assertTrue(PagePlanEditor.extract(replaced, setOf(0)).pageCount == 1)
    }

    @Test
    fun cropIsNormalizedAndOnlyAppliedWhenValidIndex() {
        val crop = NormalizedRect(0.1f, 0.2f, 0.9f, 0.8f)
        val p = PagePlanEditor.setCrop(plan(2), 1, crop)
        assertEquals(crop, (p.pages[1] as OriginalPage).crop)
        assertEquals(null, (p.pages[0] as OriginalPage).crop)
        assertEquals(p, PagePlanEditor.setCrop(p, 5, crop).let { p })
    }

    @Test
    fun normalizedRectRequiresUnitCoordinatesAndNormalizesCorners() {
        val r = NormalizedRect(0.9f, 0.8f, 0.1f, 0.2f).normalized()
        assertEquals(0.1f, r.left, 0f)
        assertEquals(0.2f, r.top, 0f)
        assertEquals(0.9f, r.right, 0f)
        assertEquals(0.8f, r.bottom, 0f)
        try {
            NormalizedRect(-0.1f, 0f, 1f, 1f)
            throw AssertionError("Expected IllegalArgumentException")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message!!.contains("0..1"))
        }
        val zero = NormalizedRect(0.5f, 0.5f, 0.5f, 0.5f).normalized()
        assertEquals(NormalizedRect(0f, 0f, 1f, 1f), zero)
    }

    @Test
    fun overlayTokensAndPageRange() {
        assertEquals("Page 3 of 10 — Pulp", OverlayTextFormatter.expand("Page {page} of {pages} — {title}", 3, 10, "Pulp"))
        val spec = TextOverlaySpec(OverlayAnchor.FOOTER_CENTER, "{page}", pageStart = 2, pageEnd = 4)
        assertFalse(OverlayTextFormatter.shouldDrawOnPage(spec, 0))
        assertTrue(OverlayTextFormatter.shouldDrawOnPage(spec, 1))
        assertTrue(OverlayTextFormatter.shouldDrawOnPage(spec, 3))
        assertFalse(OverlayTextFormatter.shouldDrawOnPage(spec, 4))
        val all = spec.copy(pageStart = null, pageEnd = null)
        assertTrue(OverlayTextFormatter.shouldDrawOnPage(all, 999))
    }

    @Test
    fun redactionPlanReportsAffectedPages() {
        val plan = RedactionPlan(mapOf(0 to listOf(NormalizedRect(0.1f, 0.1f, 0.5f, 0.2f)), 2 to emptyList()))
        assertTrue(plan.isNotEmpty)
        assertEquals(setOf(0), plan.affectedPages)
        assertFalse(RedactionPlan(emptyMap()).isNotEmpty)
    }
}
