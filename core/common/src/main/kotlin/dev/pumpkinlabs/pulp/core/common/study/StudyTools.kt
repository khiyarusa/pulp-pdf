package dev.pumpkinlabs.pulp.core.common.study

import dev.pumpkinlabs.pulp.core.common.model.Flashcard
import dev.pumpkinlabs.pulp.core.common.model.StudyNote
import dev.pumpkinlabs.pulp.core.common.model.StudySessionRecord
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

data class StudyStatistics(
    val totalSeconds: Long = 0,
    val todaySeconds: Long = 0,
    val activeDays: Int = 0,
    val streakDays: Int = 0,
    val sessionsToday: Int = 0,
)

object StudyCalculator {
    private fun startOfDay(epochMs: Long, tz: TimeZone): Long =
        Calendar.getInstance(tz).apply {
            timeInMillis = epochMs
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

    private fun previousDayStart(dayStart: Long, tz: TimeZone): Long =
        Calendar.getInstance(tz).apply {
            timeInMillis = dayStart
            add(Calendar.DAY_OF_YEAR, -1)
        }.timeInMillis

    private fun durationOf(session: StudySessionRecord, nowMs: Long): Long {
        val stored = session.durationSeconds.coerceAtLeast(0)
        if (session.endedAt != null) return stored
        val active = ((nowMs - session.startedAt) / 1000L).coerceAtLeast(0)
        return maxOf(stored, active)
    }

    fun compute(
        sessions: List<StudySessionRecord>,
        nowMs: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault(),
    ): StudyStatistics {
        if (sessions.isEmpty()) return StudyStatistics()
        val todayStart = startOfDay(nowMs, timeZone)
        val tomorrowStart = Calendar.getInstance(timeZone).apply {
            timeInMillis = todayStart
            add(Calendar.DAY_OF_YEAR, 1)
        }.timeInMillis
        var total = 0L
        var today = 0L
        var todaySessions = 0
        val days = HashSet<Long>()
        for (session in sessions) {
            val duration = durationOf(session, nowMs)
            total += duration
            val startDay = startOfDay(session.startedAt, timeZone)
            days.add(startDay)
            if (session.startedAt in todayStart until tomorrowStart) {
                today += duration
                todaySessions++
            } else if (session.endedAt == null && session.startedAt < todayStart) {
                // An active session that crossed midnight still contributes today's elapsed share.
                val elapsedToday = ((nowMs - todayStart) / 1000L).coerceAtLeast(0)
                today += elapsedToday.coerceAtMost(duration)
                todaySessions++
            }
        }
        var cursor = if (todayStart in days) todayStart else previousDayStart(todayStart, timeZone)
        var streak = 0
        while (cursor in days) {
            streak++
            cursor = previousDayStart(cursor, timeZone)
        }
        return StudyStatistics(
            totalSeconds = total,
            todaySeconds = today,
            activeDays = days.size,
            streakDays = streak,
            sessionsToday = todaySessions,
        )
    }
}

/** Pure, locale-independent study-workspace search used by the dashboard tabs. */
object StudyFilters {
    private fun q(query: String): String = query.trim().lowercase(Locale.ROOT)

    private fun contains(text: String?, needle: String): Boolean =
        !text.isNullOrEmpty() && text.lowercase(Locale.ROOT).contains(needle)

    fun notes(notes: List<StudyNote>, query: String): List<StudyNote> {
        val needle = q(query)
        if (needle.isEmpty()) return notes
        return notes.filter { n ->
            contains(n.title, needle) || contains(n.body, needle) || contains(n.chapter, needle) ||
                n.tags.any { contains(it, needle) }
        }
    }

    fun flashcards(cards: List<Flashcard>, query: String): List<Flashcard> {
        val needle = q(query)
        if (needle.isEmpty()) return cards
        return cards.filter { c ->
            contains(c.front, needle) || contains(c.back, needle) || c.tags.any { contains(it, needle) }
        }
    }

    fun highlights(highlights: List<dev.pumpkinlabs.pulp.core.common.model.AnnotationSummary>, query: String): List<dev.pumpkinlabs.pulp.core.common.model.AnnotationSummary> {
        val needle = q(query)
        if (needle.isEmpty()) return highlights
        return highlights.filter { h -> contains(h.text, needle) || contains(h.type.name, needle) }
    }

    fun snippets(snippets: List<dev.pumpkinlabs.pulp.core.common.model.TextSnippet>, query: String): List<dev.pumpkinlabs.pulp.core.common.model.TextSnippet> {
        val needle = q(query)
        if (needle.isEmpty()) return snippets
        return snippets.filter { s -> contains(s.text, needle) }
    }

    fun bookmarks(bookmarks: List<dev.pumpkinlabs.pulp.core.common.model.Bookmark>, query: String): List<dev.pumpkinlabs.pulp.core.common.model.Bookmark> {
        val needle = q(query)
        if (needle.isEmpty()) return bookmarks
        return bookmarks.filter { b -> contains(b.label, needle) || contains(b.kind.name, needle) || contains((b.pageIndex + 1).toString(), needle) }
    }
}
