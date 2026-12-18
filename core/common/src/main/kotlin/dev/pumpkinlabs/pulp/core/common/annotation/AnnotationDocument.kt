package dev.pumpkinlabs.pulp.core.common.annotation

import dev.pumpkinlabs.pulp.core.common.model.Annotation

/** Result of applying an undo/redo edit, suitable for handing to the persistence layer. */
data class AnnotationMutation(
    val removedIds: Set<String>,
    val upserted: List<Annotation>,
)

/**
 * Command-based annotation document with bounded undo/redo history. It stores annotations, not
 * rendered bitmaps, so memory use is proportional to vector geometry, not screen resolution.
 */
class AnnotationDocument(
    initial: Collection<Annotation> = emptyList(),
    private val maxHistoryEntries: Int = 120,
    private val maxHistoryBytes: Long = 12L * 1024 * 1024,
) {
    private sealed interface Edit {
        val cost: Long
        data class Add(val added: List<Annotation>) : Edit {
            override val cost: Long get() = added.sumOf { estimateCost(it) }
        }
        data class Delete(val removed: List<Annotation>) : Edit {
            override val cost: Long get() = removed.sumOf { estimateCost(it) }
        }
        data class Replace(val before: List<Annotation>, val after: List<Annotation>) : Edit {
            override val cost: Long get() = before.sumOf { estimateCost(it) } + after.sumOf { estimateCost(it) }
        }
    }

    private val items = LinkedHashMap<String, Annotation>()
    private val undoStack = ArrayDeque<Edit>()
    private val redoStack = ArrayDeque<Edit>()
    private var undoBytes = 0L
    private var redoBytes = 0L

    var revision: Long = 0L
        private set

    init {
        for (a in initial) items[a.id] = a
    }

    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()
    val undoDepth: Int get() = undoStack.size
    val redoDepth: Int get() = redoStack.size
    val size: Int get() = items.size

    fun nextZIndex(): Int = (items.values.maxOfOrNull { it.zIndex } ?: 0) + 1

    fun get(id: String): Annotation? = items[id]

    fun all(): List<Annotation> = items.values.sortedWith(compareBy<Annotation> { it.pageIndex }.thenBy { it.zIndex }.thenBy { it.createdAt })

    fun page(pageIndex: Int): List<Annotation> = all().filter { it.pageIndex == pageIndex }

    fun add(annotations: Collection<Annotation>): AnnotationMutation? {
        val fresh = annotations.filter { it.id.isNotBlank() && it.id !in items }
        if (fresh.isEmpty()) return null
        val edit = Edit.Add(fresh)
        execute(edit)
        pushUndo(edit)
        return AnnotationMutation(emptySet(), fresh)
    }

    fun remove(ids: Collection<String>): AnnotationMutation? {
        val removed = ids.mapNotNull { items[it] }
        if (removed.isEmpty()) return null
        val edit = Edit.Delete(removed)
        execute(edit)
        pushUndo(edit)
        return AnnotationMutation(removed.map { it.id }.toSet(), emptyList())
    }

    /**
     * Replaces existing annotations with updated versions. Unknown ids are inserted as additions.
     * No-op replacements (equal objects) are ignored.
     */
    fun replace(updated: Collection<Annotation>): AnnotationMutation? {
        val before = mutableListOf<Annotation>()
        val after = mutableListOf<Annotation>()
        for (u in updated) {
            val existing = items[u.id]
            if (existing == null) {
                after.add(u)
            } else if (existing != u) {
                before.add(existing)
                after.add(u)
            }
        }
        if (before.isEmpty() && after.isEmpty()) return null
        val edit = Edit.Replace(before, after)
        execute(edit)
        pushUndo(edit)
        return AnnotationMutation(emptySet(), after)
    }

    /**
     * Combined replace/remove operation (used by the geometric eraser, which can delete objects
     * and replace or insert fragments in one undoable step).
     */
    fun applyChange(removedIds: Collection<String>, upserted: Collection<Annotation>): AnnotationMutation? {
        val removedSet = removedIds.toSet()
        val before = LinkedHashMap<String, Annotation>()
        for (id in removedSet) items[id]?.let { before[id] = it }
        val after = LinkedHashMap<String, Annotation>()
        for (u in upserted) {
            val existing = items[u.id]
            if (u.id in removedSet) {
                // Remove then insert (a replacement that keeps the same id, or a new insert).
                after[u.id] = u
            } else if (existing == null) {
                after[u.id] = u
            } else if (existing != u) {
                before.putIfAbsent(u.id, existing)
                after[u.id] = u
            }
        }
        if (before.isEmpty() && after.isEmpty()) return null
        val edit = Edit.Replace(before.values.toList(), after.values.toList())
        execute(edit)
        pushUndo(edit)
        return mutationOf(edit)
    }

    fun undo(): AnnotationMutation? {
        val edit = undoStack.removeLastOrNull() ?: return null
        undoBytes -= edit.cost
        val inverse = invert(edit)
        execute(inverse)
        redoStack.addLast(edit)
        redoBytes += edit.cost
        revision++
        return mutationOf(inverse)
    }

    fun redo(): AnnotationMutation? {
        val edit = redoStack.removeLastOrNull() ?: return null
        redoBytes -= edit.cost
        execute(edit)
        undoStack.addLast(edit)
        undoBytes += edit.cost
        revision++
        return mutationOf(edit)
    }

    fun clearHistory() {
        undoStack.clear()
        redoStack.clear()
        undoBytes = 0
        redoBytes = 0
    }

    /** Replace whole document contents without recording history (used for draft recovery/merge). */
    fun reset(annotations: Collection<Annotation>) {
        items.clear()
        annotations.forEach { items[it.id] = it }
        clearHistory()
        revision++
    }

    private fun execute(edit: Edit) {
        when (edit) {
            is Edit.Add -> edit.added.forEach { items[it.id] = it }
            is Edit.Delete -> edit.removed.forEach { items.remove(it.id) }
            is Edit.Replace -> {
                edit.before.forEach { items.remove(it.id) }
                edit.after.forEach { items[it.id] = it }
            }
        }
        revision++
    }

    private fun invert(edit: Edit): Edit = when (edit) {
        is Edit.Add -> Edit.Delete(edit.added)
        is Edit.Delete -> Edit.Add(edit.removed)
        is Edit.Replace -> Edit.Replace(edit.after, edit.before)
    }

    private fun mutationOf(edit: Edit): AnnotationMutation = when (edit) {
        is Edit.Add -> AnnotationMutation(emptySet(), edit.added)
        is Edit.Delete -> AnnotationMutation(edit.removed.map { it.id }.toSet(), emptyList())
        is Edit.Replace -> AnnotationMutation(edit.before.map { it.id }.toSet(), edit.after)
    }

    private fun pushUndo(edit: Edit) {
        undoStack.addLast(edit)
        undoBytes += edit.cost
        redoStack.clear()
        redoBytes = 0
        trim(undoStack, isUndo = true)
        revision++
        if (revision == Long.MAX_VALUE) revision = 0
    }

    private fun trim(stack: ArrayDeque<Edit>, isUndo: Boolean) {
        while (stack.size > maxHistoryEntries || currentBytes(isUndo) > maxHistoryBytes) {
            if (stack.size <= 1) break
            val dropped = stack.removeFirst()
            if (isUndo) undoBytes -= dropped.cost else redoBytes -= dropped.cost
        }
    }

    private fun currentBytes(isUndo: Boolean): Long = if (isUndo) undoBytes else redoBytes

    companion object {
        fun estimateCost(a: Annotation): Long =
            96L + a.points.size * 32L + a.rects.size * 24L + a.text.length * 2L + (a.imageBytes?.size ?: 0)

        fun cloneForClipboard(a: Annotation): Annotation = a.copy(locked = false)
    }
}
