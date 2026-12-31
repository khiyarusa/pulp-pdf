package dev.pumpkinlabs.pulp.feature.library

import dev.pumpkinlabs.pulp.core.common.model.DocumentSummary
import dev.pumpkinlabs.pulp.core.common.model.ReadingStatus

/** Pure filtering, sorting and continue-reading selection for the library (unit-tested on JVM). */
object LibraryLogic {
    fun isFinished(book: DocumentSummary): Boolean =
        book.readingStatus == ReadingStatus.FINISHED || book.readingProgress >= 0.995f

    fun isReading(book: DocumentSummary): Boolean =
        !isFinished(book) && (book.readingStatus == ReadingStatus.IN_PROGRESS || book.readingProgress > 0.001f)

    fun apply(
        books: List<DocumentSummary>,
        filter: LibraryFilter,
        sort: LibrarySort,
        query: String,
        contains: (String, String) -> Boolean,
    ): List<DocumentSummary> {
        val q = query.trim()
        val filtered = books.filter { book ->
            val matchesFilter = when (filter) {
                LibraryFilter.ALL -> true
                LibraryFilter.READING -> isReading(book)
                LibraryFilter.FAVORITES -> book.favorite
                LibraryFilter.FINISHED -> isFinished(book)
            }
            val matchesQuery = q.isEmpty() || contains(book.title, q) || contains(book.author, q)
            matchesFilter && matchesQuery
        }
        return when (sort) {
            LibrarySort.RECENT_READ -> filtered.sortedWith(
                compareByDescending<DocumentSummary> { it.lastOpenedAt ?: Long.MIN_VALUE }.thenByDescending { it.addedAt },
            )
            LibrarySort.RECENT_ADDED -> filtered.sortedByDescending { it.addedAt }
            LibrarySort.TITLE -> filtered.sortedBy { it.title.lowercase() }
            LibrarySort.PROGRESS -> filtered.sortedByDescending { it.readingProgress }
        }
    }

    fun continueBook(books: List<DocumentSummary>): DocumentSummary? =
        books.filter { it.lastOpenedAt != null && !isFinished(it) }.maxByOrNull { it.lastOpenedAt ?: 0L }
            ?: books.maxByOrNull { it.addedAt }
}
