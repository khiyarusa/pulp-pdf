package dev.pumpkinlabs.pulp.feature.library

import dev.pumpkinlabs.pulp.core.common.model.DocumentSummary
import dev.pumpkinlabs.pulp.core.common.model.ReadingStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LibraryLogicTest {
    private fun book(
        id: String,
        title: String,
        author: String = "",
        progress: Float = 0f,
        status: ReadingStatus = ReadingStatus.UNREAD,
        favorite: Boolean = false,
        addedAt: Long = 0,
        lastOpenedAt: Long? = null,
    ) = DocumentSummary(
        id = id, title = title, author = author, uri = "file:///$id.pdf",
        readingProgress = progress, readingStatus = status, favorite = favorite,
        addedAt = addedAt, lastOpenedAt = lastOpenedAt,
    )

    private val contains: (String, String) -> Boolean = { haystack, needle -> haystack.contains(needle, ignoreCase = true) }

    private val books = listOf(
        book("a", "The Art of Reading", "Amin", progress = 0.4f, status = ReadingStatus.IN_PROGRESS, favorite = true, addedAt = 100, lastOpenedAt = 500),
        book("b", "Pulp Design Systems", "Pumpkin Labs", progress = 1f, status = ReadingStatus.FINISHED, addedAt = 300, lastOpenedAt = 900),
        book("c", "Algorithms Notes", "Sara", progress = 0f, addedAt = 200),
        book("d", "Persian Typography", "Reza", progress = 0.1f, status = ReadingStatus.IN_PROGRESS, addedAt = 400, lastOpenedAt = 700),
    )

    @Test
    fun filterShouldSelectReadingFavoritesAndFinished() {
        assertEquals(listOf("d", "a"), LibraryLogic.apply(books, LibraryFilter.READING, LibrarySort.RECENT_READ, "", contains).map { it.id })
        assertEquals(listOf("a"), LibraryLogic.apply(books, LibraryFilter.FAVORITES, LibrarySort.RECENT_READ, "", contains).map { it.id })
        assertEquals(listOf("b"), LibraryLogic.apply(books, LibraryFilter.FINISHED, LibrarySort.RECENT_READ, "", contains).map { it.id })
        assertEquals(4, LibraryLogic.apply(books, LibraryFilter.ALL, LibrarySort.RECENT_READ, "", contains).size)
    }

    @Test
    fun sortShouldOrderByReadAddedTitleAndProgress() {
        assertEquals(listOf("b", "d", "a", "c"), LibraryLogic.apply(books, LibraryFilter.ALL, LibrarySort.RECENT_READ, "", contains).map { it.id })
        assertEquals(listOf("d", "b", "c", "a"), LibraryLogic.apply(books, LibraryFilter.ALL, LibrarySort.RECENT_ADDED, "", contains).map { it.id })
        assertEquals(listOf("c", "d", "b", "a"), LibraryLogic.apply(books, LibraryFilter.ALL, LibrarySort.TITLE, "", contains).map { it.id })
        assertEquals(listOf("b", "a", "d", "c"), LibraryLogic.apply(books, LibraryFilter.ALL, LibrarySort.PROGRESS, "", contains).map { it.id })
    }

    @Test
    fun searchShouldMatchTitleAndAuthorAndCombineWithFilter() {
        assertEquals(listOf("a"), LibraryLogic.apply(books, LibraryFilter.ALL, LibrarySort.RECENT_READ, "art", contains).map { it.id })
        assertEquals(listOf("b"), LibraryLogic.apply(books, LibraryFilter.ALL, LibrarySort.RECENT_READ, "pumpkin", contains).map { it.id })
        assertEquals(emptyList<String>(), LibraryLogic.apply(books, LibraryFilter.FAVORITES, LibrarySort.RECENT_READ, "pulp", contains).map { it.id })
        assertEquals(4, LibraryLogic.apply(books, LibraryFilter.ALL, LibrarySort.RECENT_READ, "   ", contains).size)
    }

    @Test
    fun continueBookShouldPickMostRecentlyReadUnfinishedOrFallbackToNewest() {
        assertEquals("d", LibraryLogic.continueBook(books)?.id)
        val finishedOnly = books.filter { it.id == "b" }
        assertEquals("b", LibraryLogic.continueBook(finishedOnly)?.id)
        val neverOpened = books.filter { it.id == "c" }
        assertEquals("c", LibraryLogic.continueBook(neverOpened)?.id)
        assertNull(LibraryLogic.continueBook(emptyList()))
    }

    @Test
    fun progressNearOneShouldCountAsFinished() {
        val almost = book("x", "X", progress = 0.999f)
        assertEquals(true, LibraryLogic.isFinished(almost))
        assertEquals(false, LibraryLogic.isReading(almost))
        val reading = book("y", "Y", progress = 0.01f)
        assertEquals(true, LibraryLogic.isReading(reading))
        assertEquals(false, LibraryLogic.isFinished(reading))
    }
}
