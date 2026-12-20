package dev.pumpkinlabs.pulp.core.common.study

import dev.pumpkinlabs.pulp.core.common.model.AnnotationSummary
import dev.pumpkinlabs.pulp.core.common.model.AnnotationType
import dev.pumpkinlabs.pulp.core.common.model.Bookmark
import dev.pumpkinlabs.pulp.core.common.model.BookmarkKind
import dev.pumpkinlabs.pulp.core.common.model.Flashcard
import dev.pumpkinlabs.pulp.core.common.model.PageBox
import dev.pumpkinlabs.pulp.core.common.model.StudyNote
import dev.pumpkinlabs.pulp.core.common.model.StudySessionRecord
import dev.pumpkinlabs.pulp.core.common.model.TextSnippet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class StudyToolsTest {
    private val utc = TimeZone.getTimeZone("UTC")

    private fun at(day: Int, hour: Int, minute: Int = 0): Long =
        Calendar.getInstance(utc).apply {
            clear()
            set(2026, Calendar.MARCH, day, hour, minute, 0)
        }.timeInMillis

    private fun ended(id: String, day: Int, seconds: Long) = StudySessionRecord(
        id = id,
        startedAt = at(day, 10),
        endedAt = at(day, 10) + seconds * 1000,
        durationSeconds = seconds,
    )

    @Test
    fun emptySessionsProduceZeroStatistics() {
        val stats = StudyCalculator.compute(emptyList(), at(10, 12), utc)
        assertEquals(StudyStatistics(), stats)
    }

    @Test
    fun computesTodayTotalsAndActiveDayStreak() {
        val sessions = listOf(
            ended("a", 8, 600),
            ended("b", 9, 900),
            ended("c", 10, 1200),
            ended("d", 10, 300),
            ended("e", 5, 500),
        )
        val now = at(10, 18)
        val stats = StudyCalculator.compute(sessions, now, utc)
        assertEquals(3500, stats.totalSeconds)
        assertEquals(1500, stats.todaySeconds)
        assertEquals(2, stats.sessionsToday)
        assertEquals(4, stats.activeDays)
        assertEquals(3, stats.streakDays)
    }

    @Test
    fun streakSurvivesUntilYesterdayButBreaksAfterAGap() {
        val twoDaysAgoOnly = listOf(ended("a", 7, 60), ended("b", 8, 60))
        val stats = StudyCalculator.compute(twoDaysAgoOnly, at(10, 12), utc)
        assertEquals(0, stats.streakDays)

        val yesterdayAndBefore = listOf(ended("a", 8, 60), ended("b", 9, 60))
        val withYesterday = StudyCalculator.compute(yesterdayAndBefore, at(10, 12), utc)
        assertEquals(2, withYesterday.streakDays)
        assertEquals(0, withYesterday.todaySeconds)
    }

    @Test
    fun activeSessionCountsElapsedTimeAndCrossesMidnight() {
        val started = at(9, 23, 50)
        val now = at(10, 0, 0) + 30_000
        val active = StudySessionRecord(
            id = "live",
            documentId = "d",
            startedAt = started,
            endedAt = null,
            durationSeconds = 20,
        )
        val stats = StudyCalculator.compute(listOf(active), now, utc)
        assertTrue(stats.totalSeconds >= 40)
        assertEquals(30, stats.todaySeconds)
        assertEquals(1, stats.sessionsToday)
        assertEquals(1, stats.streakDays)
    }

    @Test
    fun dailyGoalProgressAndRemainingMinutesClampSafely() {
        val stats = StudyStatistics(todaySeconds = 600)
        assertEquals(0.5f, StudyCalculator.dailyGoalProgress(stats, 20), 0.0001f)
        assertEquals(10, StudyCalculator.remainingGoalMinutes(stats, 20))
        val met = StudyStatistics(todaySeconds = 3600)
        assertEquals(1f, StudyCalculator.dailyGoalProgress(met, 20), 0.0001f)
        assertEquals(0, StudyCalculator.remainingGoalMinutes(met, 20))
        // Invalid goals fall back to the 20-minute default instead of dividing by zero.
        assertEquals(0.5f, StudyCalculator.dailyGoalProgress(stats, 0), 0.0001f)
        assertEquals(0.5f, StudyCalculator.dailyGoalProgress(stats, -5), 0.0001f)
        assertEquals(15, StudyCalculator.remainingGoalMinutes(StudyStatistics(todaySeconds = 300), 0))
        // Partial minutes round up so "minutes left" never shows 0 before the goal is met.
        assertEquals(1, StudyCalculator.remainingGoalMinutes(StudyStatistics(todaySeconds = 1190), 20))
    }

    @Test
    fun studyExportBuildsMarkdownSectionsAndHandlesEmptyData() {
        val empty = StudyExport.buildMarkdown(emptyList(), emptyList(), emptyList(), emptyList(), emptyList()) { "General" }
        assertTrue(empty.contains("# Pulp study export"))
        assertTrue(empty.contains("No study items yet"))

        val note = StudyNote(id = "n1", documentId = "d1", pageIndex = 2, chapter = "Ch 1", title = "Newton", body = "Force equals mass times acceleration.", tags = listOf("physics"))
        val card = Flashcard(id = "c1", documentId = "d1", front = "Unit of force?", back = "Newton", reviews = 3)
        val snippet = TextSnippet(id = "s1", documentId = "d1", pageIndex = 0, text = "Inertia\nstays")
        val highlight = AnnotationSummary(
            id = "h1", documentId = "d1", pageIndex = 1, type = AnnotationType.HIGHLIGHT_TEXT,
            text = "Momentum is conserved", colorArgb = 0xFFFFD43B, createdAt = 0, updatedAt = 0,
            bounds = PageBox(0f, 0f, 1f, 1f),
        )
        val bookmark = Bookmark(id = "b1", documentId = "missing", pageIndex = 4, label = "", kind = BookmarkKind.IMPORTANT_PAGE)
        val md = StudyExport.buildMarkdown(listOf(note), listOf(card), listOf(snippet), listOf(highlight), listOf(bookmark)) { id ->
            if (id == "d1") "Physics" else "General"
        }
        assertTrue(md.contains("## Notes (1)"))
        assertTrue(md.contains("### Newton"))
        assertTrue(md.contains("Physics · Page 3 · Ch 1"))
        assertTrue(md.contains("Force equals mass times acceleration."))
        assertTrue(md.contains("#physics"))
        assertTrue(md.contains("## Flashcards (1)"))
        assertTrue(md.contains("**Q:** Unit of force?"))
        assertTrue(md.contains("**A:** Newton"))
        assertTrue(md.contains("3 reviews"))
        assertTrue(md.contains("## Snippets (1)"))
        assertTrue(md.contains("> Inertia\n> stays"))
        assertTrue(md.contains("Physics, Page 1"))
        assertTrue(md.contains("## Highlights (1)"))
        assertTrue(md.contains("Momentum is conserved — Physics, Page 2"))
        assertTrue(md.contains("## Bookmarks (1)"))
        assertTrue(md.contains("Important page — General, Page 5"))
        assertTrue(md.contains("Exported locally from Pulp"))
    }

    @Test
    fun recentActivityBucketsSessionsAcrossDaysAndHandlesMidnight() {
        val empty = StudyCalculator.recentActivity(emptyList(), days = 7, nowMs = at(10, 12), timeZone = utc)
        assertEquals(7, empty.size)
        assertTrue(empty.all { it.seconds == 0L })
        assertTrue(empty.last().isToday)
        assertTrue(empty.dropLast(1).none { it.isToday })
        assertTrue(empty.zipWithNext().all { (a, b) -> a.dayStartMs < b.dayStartMs })

        val sessions = listOf(
            ended("d8", 8, 600),
            ended("d9", 9, 900),
            ended("d10", 10, 300),
            ended("old", 1, 120),
        )
        val activity = StudyCalculator.recentActivity(sessions, days = 7, nowMs = at(10, 15), timeZone = utc)
        assertEquals(7, activity.size)
        // Day 8 is 3 days before day 10: index 3 (indices 0..6 end at day 10).
        assertEquals(600, activity[4].seconds)
        assertEquals(900, activity[5].seconds)
        assertEquals(300, activity[6].seconds)
        assertTrue(activity[6].isToday)
        // The session from day 1 is outside the 7-day window.
        assertEquals(0L, activity.sumOf { it.seconds } - 1800L)

        val active = StudySessionRecord(id = "live", startedAt = at(9, 23, 50), endedAt = null, durationSeconds = 20)
        val live = StudyCalculator.recentActivity(listOf(active), days = 3, nowMs = at(10, 0, 0) + 30_000, timeZone = utc)
        assertEquals(30, live[2].seconds)
        // The active session started 10m10s before midnight+30s: 600s stay on the starting day
        // and the 30s elapsed after midnight count toward today.
        assertEquals(600, live[1].seconds)
        // Day ranges are clamped safely.
        assertEquals(1, StudyCalculator.recentActivity(emptyList(), days = 0, nowMs = at(10, 12), timeZone = utc).size)
        assertEquals(60, StudyCalculator.recentActivity(emptyList(), days = 999, nowMs = at(10, 12), timeZone = utc).size)
    }

    @Test
    fun filtersCanScopeToASingleDocument() {
        val notes = listOf(
            StudyNote(id = "n1", documentId = "d1", title = "Physics", body = "Force"),
            StudyNote(id = "n2", documentId = "d2", title = "Physics", body = "Optics"),
            StudyNote(id = "n3", documentId = null, title = "General", body = ""),
        )
        assertEquals(listOf("n1"), StudyFilters.notes(notes, "", "d1").map { it.id })
        assertEquals(listOf("n2"), StudyFilters.notes(notes, "optics", "d2").map { it.id })
        assertTrue(StudyFilters.notes(notes, "", "missing").isEmpty())
        assertEquals(3, StudyFilters.notes(notes, "", null).size)

        val cards = listOf(
            Flashcard(id = "c1", documentId = "d1", front = "Q1", back = "A1"),
            Flashcard(id = "c2", documentId = "d2", front = "Q2", back = "A2"),
        )
        assertEquals(listOf("c1"), StudyFilters.flashcards(cards, "", "d1").map { it.id })
        val highlights = listOf(
            AnnotationSummary("h1", "d1", 0, AnnotationType.HIGHLIGHT_TEXT, "one", 0xFFFFD43B, 0, 0, PageBox(0f, 0f, 1f, 1f)),
            AnnotationSummary("h2", "d2", 0, AnnotationType.HIGHLIGHT_TEXT, "two", 0xFFFFD43B, 0, 0, PageBox(0f, 0f, 1f, 1f)),
        )
        assertEquals(listOf("h1"), StudyFilters.highlights(highlights, "", "d1").map { it.id })
        val snippets = listOf(
            TextSnippet("s1", "d1", 0, "alpha"),
            TextSnippet("s2", "d2", 0, "beta"),
        )
        assertEquals(listOf("s2"), StudyFilters.snippets(snippets, "", "d2").map { it.id })
        val bookmarks = listOf(
            Bookmark("b1", "d1", 0, "one"),
            Bookmark("b2", "d2", 0, "two"),
        )
        assertEquals(listOf("b1"), StudyFilters.bookmarks(bookmarks, "", "d1").map { it.id })
    }

    @Test
    fun flashcardCsvEscapesCommasQuotesAndNewlines() {
        val cards = listOf(
            Flashcard(id = "c1", documentId = "d1", pageIndex = 2, front = "What is \"force\"?", back = "Mass, times\nacceleration", tags = listOf("physics", "unit 1"), dueAt = 1000, intervalDays = 2.5f, reviews = 4),
            Flashcard(id = "c2", documentId = null, front = "Simple", back = "", dueAt = 0),
        )
        val csv = FlashcardCsvExport.build(cards) { id -> if (id == "d1") "Physics, 101" else "General" }
        assertTrue(csv.startsWith("Front,Back,Tags,Document,Page,DueEpochMs,IntervalDays,Reviews\n"))
        assertTrue(csv.contains("\"What is \"\"force\"\"?\",\"Mass, times\nacceleration\",physics unit 1,\"Physics, 101\",3,1000,2.5,4\n"))
        assertTrue(csv.contains("Simple,,,General,,0,0.0,0"))
        val csvEmpty = FlashcardCsvExport.build(emptyList()) { "General" }
        assertEquals("Front,Back,Tags,Document,Page,DueEpochMs,IntervalDays,Reviews", csvEmpty.trim())
    }

    @Test
    fun filtersAreCaseInsensitiveAndIgnoreBlankQueries() {
        val notes = listOf(
            StudyNote(id = "1", title = "Biology chapter", body = "Cells and mitochondria", tags = listOf("science")),
            StudyNote(id = "2", title = "History", body = "Ancient trade routes", chapter = "Silk Road"),
        )
        assertEquals(notes, StudyFilters.notes(notes, "  "))
        assertEquals(listOf("1"), StudyFilters.notes(notes, "MITO").map { it.id })
        assertEquals(listOf("2"), StudyFilters.notes(notes, "silk").map { it.id })
        assertEquals(listOf("1"), StudyFilters.notes(notes, "science").map { it.id })

        val cards = listOf(
            Flashcard(id = "c1", front = "Capital of France", back = "Paris", tags = listOf("geo")),
            Flashcard(id = "c2", front = "Water formula", back = "H2O"),
        )
        assertEquals(listOf("c1"), StudyFilters.flashcards(cards, "PARIS").map { it.id })
        assertEquals(listOf("c2"), StudyFilters.flashcards(cards, "h2o").map { it.id })

        val highlights = listOf(
            AnnotationSummary(
                id = "h1", documentId = "d", pageIndex = 0, type = AnnotationType.HIGHLIGHT_TEXT,
                text = "Newton's first law", colorArgb = 0xFFFFD43B, createdAt = 0, updatedAt = 0,
                bounds = PageBox(0f, 0f, 1f, 1f),
            ),
            AnnotationSummary(
                id = "h2", documentId = "d", pageIndex = 1, type = AnnotationType.INK,
                text = "", colorArgb = 0xFF1A1A1A, createdAt = 0, updatedAt = 0,
                bounds = PageBox(0f, 0f, 1f, 1f),
            ),
        )
        assertEquals(listOf("h1"), StudyFilters.highlights(highlights, "newton").map { it.id })
        assertEquals(listOf("h2"), StudyFilters.highlights(highlights, "INK").map { it.id })

        val snippets = listOf(
            TextSnippet(id = "s1", documentId = "d", pageIndex = 0, text = "Osmosis is diffusion of water"),
            TextSnippet(id = "s2", documentId = "d", pageIndex = 1, text = "Mitosis"),
        )
        assertEquals(listOf("s1"), StudyFilters.snippets(snippets, "water").map { it.id })

        val bookmarks = listOf(
            Bookmark(id = "b1", documentId = "d", pageIndex = 2, label = "Kinematics", kind = BookmarkKind.BOOKMARK),
            Bookmark(id = "b2", documentId = "d", pageIndex = 5, label = "", kind = BookmarkKind.IMPORTANT_PAGE),
        )
        assertEquals(listOf("b1"), StudyFilters.bookmarks(bookmarks, "kinematics").map { it.id })
        assertEquals(listOf("b2"), StudyFilters.bookmarks(bookmarks, "important").map { it.id })
        assertEquals(listOf("b1"), StudyFilters.bookmarks(bookmarks, "3").map { it.id })
    }
}
