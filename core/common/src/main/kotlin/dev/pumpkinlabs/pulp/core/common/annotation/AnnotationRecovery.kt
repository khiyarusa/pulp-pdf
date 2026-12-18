package dev.pumpkinlabs.pulp.core.common.annotation

import dev.pumpkinlabs.pulp.core.common.model.Annotation

/**
 * Crash-recovery merge policy. Database rows are authoritative unless the recovery draft holds a
 * strictly newer edit for the same id; draft-only annotations are restored, and database-only
 * annotations are never deleted. Recovery therefore cannot roll back committed work and is
 * idempotent across repeated crashes.
 */
object AnnotationRecovery {

    fun merge(
        databaseAnnotations: List<Annotation>,
        draftAnnotations: List<Annotation>,
        documentId: String,
        previewId: String = "__pulp_preview__",
    ): List<Annotation> {
        val merged = LinkedHashMap<String, Annotation>()
        for (a in databaseAnnotations) {
            if (a.documentId == documentId) merged[a.id] = a
        }
        val dbById = databaseAnnotations.associateBy { it.id }
        for (draft in draftAnnotations) {
            if (draft.id == previewId || draft.documentId != documentId) continue
            val existing = dbById[draft.id]
            if (existing == null || isNewer(draft, existing)) {
                merged[draft.id] = draft
            }
        }
        return merged.values.toList()
    }

    fun isNewer(candidate: Annotation, existing: Annotation): Boolean {
        val cTime = if (candidate.updatedAt > 0L) candidate.updatedAt else candidate.createdAt
        val eTime = if (existing.updatedAt > 0L) existing.updatedAt else existing.createdAt
        if (cTime != eTime) return cTime > eTime
        return candidate != existing
    }
}
