package dev.pumpkinlabs.pulp.core.common.annotation

import dev.pumpkinlabs.pulp.core.common.model.Annotation
import dev.pumpkinlabs.pulp.core.common.model.AnnotationStyle
import dev.pumpkinlabs.pulp.core.common.model.AnnotationType
import dev.pumpkinlabs.pulp.core.common.model.StrokePoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class AnnotationRecoveryTest {
    private fun annotation(id: String, updatedAt: Long, x: Float = 10f, doc: String = "doc") = Annotation(
        id = id,
        documentId = doc,
        pageIndex = 0,
        type = AnnotationType.INK,
        style = AnnotationStyle(widthPt = 2f),
        points = listOf(StrokePoint(x, 20f), StrokePoint(x + 10f, 20f)),
        updatedAt = updatedAt,
        createdAt = 1L,
    )

    @Test
    fun draftNeverDeletesNewerDatabaseAnnotations() {
        val db = listOf(
            annotation("kept-db", 100L),
            annotation("newer-edited", 300L, x = 60f),
            annotation("older-edited", 100L, x = 10f),
        )
        val draft = listOf(
            annotation("older-edited", 200L, x = 25f),
            annotation("draft-only", 180L, x = 30f),
            annotation("__pulp_preview__", 999L, x = 5f),
        )
        val merged = AnnotationRecovery.merge(db, draft, "doc")
        val byId = merged.associateBy { it.id }
        assertTrue("kept-db" in byId)
        assertEquals(300L, byId.getValue("newer-edited").updatedAt) // newer DB edit wins
        assertEquals(60f, byId.getValue("newer-edited").points.first().x, 0.001f)
        assertEquals(200L, byId.getValue("older-edited").updatedAt) // newer draft edit wins
        assertTrue("draft-only" in byId)
        assertTrue("__pulp_preview__" !in byId)
        assertEquals(4, merged.size)
        // Repeated recovery is idempotent.
        assertEquals(merged, AnnotationRecovery.merge(db, draft, "doc"))
    }

    @Test
    fun foreignDocumentAnnotationsAreIgnored() {
        val db = listOf(annotation("a", 10L))
        val draft = listOf(annotation("b", 20L, doc = "other"), annotation("c", 20L))
        val merged = AnnotationRecovery.merge(db, draft, "doc")
        assertEquals(setOf("a", "c"), merged.map { it.id }.toSet())
    }

    @Test
    fun draftCodecEncodeEnforcesDocumentIdLimit() {
        val draft = AnnotationDraft("x".repeat(4097), 1L, emptyList())
        assertThrows(DraftCodecException::class.java) { AnnotationDraftCodec.encode(draft) }
    }
}
