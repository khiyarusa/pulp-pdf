package dev.pumpkinlabs.pulp.core.common.annotation

import dev.pumpkinlabs.pulp.core.common.model.Annotation
import dev.pumpkinlabs.pulp.core.common.model.AnnotationType
import dev.pumpkinlabs.pulp.core.common.model.StrokePoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AnnotationDocumentTest {
    private fun a(id: String, page: Int = 0, z: Int = 0, x: Float = 10f): Annotation = Annotation(
        id = id, documentId = "d", pageIndex = page, type = AnnotationType.INK,
        points = listOf(StrokePoint(x, 10f), StrokePoint(x + 5f, 20f)), zIndex = z, createdAt = z.toLong(),
    )

    @Test
    fun addRemoveUndoRedo() {
        val doc = AnnotationDocument()
        val add = doc.add(listOf(a("a", z = 1), a("b", z = 2)))
        assertEquals(2, doc.size)
        assertTrue(doc.canUndo)
        assertFalse(doc.canRedo)
        assertNotNull(add)
        val remove = doc.remove(listOf("a"))!!
        assertEquals(setOf("a"), remove.removedIds)
        assertEquals(1, doc.size)
        val undoRemove = doc.undo()!!
        assertEquals(listOf("a"), undoRemove.upserted.map { it.id })
        assertEquals(2, doc.size)
        val undoAdd = doc.undo()!!
        assertEquals(setOf("a", "b"), undoAdd.removedIds)
        assertEquals(0, doc.size)
        assertNull(doc.undo())
        assertTrue(doc.canRedo)
        doc.redo()
        assertEquals(2, doc.size)
    }

    @Test
    fun newEditClearsRedo() {
        val doc = AnnotationDocument()
        doc.add(listOf(a("a")))
        doc.undo()
        assertTrue(doc.canRedo)
        doc.add(listOf(a("b")))
        assertFalse(doc.canRedo)
        assertNull(doc.redo())
        assertEquals(listOf("b"), doc.all().map { it.id })
    }

    @Test
    fun duplicateIdsAreIgnoredOnAdd() {
        val doc = AnnotationDocument(listOf(a("a")))
        assertNull(doc.add(listOf(a("a", x = 99f))))
        assertEquals(10f, doc.get("a")!!.points[0].x, 0f)
        assertFalse(doc.canUndo)
    }

    @Test
    fun replaceUndoRestoresExactOldObject() {
        val original = a("a", z = 1)
        val doc = AnnotationDocument(listOf(original))
        val changed = original.copy(points = original.points + StrokePoint(50f, 60f))
        val mutation = doc.replace(listOf(changed))!!
        assertEquals(listOf("a"), mutation.upserted.map { it.id })
        assertEquals(3, doc.get("a")!!.points.size)
        val undo = doc.undo()!!
        assertEquals(setOf("a"), undo.removedIds)
        assertEquals(2, undo.upserted.single().points.size)
        assertEquals(original, doc.get("a"))
        doc.redo()
        assertEquals(3, doc.get("a")!!.points.size)
    }

    @Test
    fun replaceIsNoOpForEqualObjects() {
        val original = a("a")
        val doc = AnnotationDocument(listOf(original))
        assertNull(doc.replace(listOf(original.copy())))
        assertFalse(doc.canUndo)
    }

    @Test
    fun replaceUnknownIdInserts() {
        val doc = AnnotationDocument()
        val mutation = doc.replace(listOf(a("new")))!!
        assertEquals("new", mutation.upserted.single().id)
        assertEquals(1, doc.size)
    }

    @Test
    fun historyHonorsEntryLimit() {
        val doc = AnnotationDocument(maxHistoryEntries = 3)
        repeat(10) { doc.add(listOf(a("n$it"))) }
        assertEquals(3, doc.undoDepth)
        repeat(3) { assertNotNull(doc.undo()) }
        assertNull(doc.undo())
        assertEquals(7, doc.size)
    }

    @Test
    fun historyHonorsByteBudget() {
        val big = a("big").copy(
            points = List(2000) { StrokePoint(it.toFloat(), it.toFloat()) },
            imageBytes = ByteArray(20_000),
        )
        val doc = AnnotationDocument(maxHistoryBytes = 30_000)
        doc.add(listOf(big))
        doc.add(listOf(a("small")))
        // Adding the small stroke must have evicted the large edit to stay within the byte budget.
        assertEquals(1, doc.undoDepth)
    }

    @Test
    fun orderingIsPageThenZThenCreated() {
        val doc = AnnotationDocument(listOf(a("c", page = 1, z = 1), a("b", page = 0, z = 2), a("a", page = 0, z = 1)))
        assertEquals(listOf("a", "b", "c"), doc.all().map { it.id })
        assertEquals(3, doc.nextZIndex())
        assertEquals(listOf("a", "b"), doc.page(0).map { it.id })
    }

    @Test
    fun resetClearsHistoryAndReplacesContent() {
        val doc = AnnotationDocument(listOf(a("a")))
        doc.add(listOf(a("b")))
        doc.reset(listOf(a("c")))
        assertEquals(listOf("c"), doc.all().map { it.id })
        assertFalse(doc.canUndo)
        assertFalse(doc.canRedo)
    }
}
