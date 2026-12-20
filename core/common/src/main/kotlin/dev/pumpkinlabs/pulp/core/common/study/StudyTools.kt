package dev.pumpkinlabs.pulp.core.common.study

import dev.pumpkinlabs.pulp.core.common.model.AnnotationSummary
import dev.pumpkinlabs.pulp.core.common.model.Bookmark
import dev.pumpkinlabs.pulp.core.common.model.BookmarkKind
import dev.pumpkinlabs.pulp.core.common.model.Flashcard
import dev.pumpkinlabs.pulp.core.common.model.StudyNote
import dev.pumpkinlabs.pulp.core.common.model.StudySessionRecord
import dev.pumpkinlabs.pulp.core.common.model.TextSnippet
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

data class DayActivity(
    val dayStartMs: Long,
    val seconds: Long,
    val isToday: Boolean,
)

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

    /**
     * Per-day study seconds for the last [days] calendar days in [timeZone], ordered oldest to
     * newest with the last entry being today. Active sessions that cross midnight contribute their
     * elapsed portion to today and the remainder to their starting day.
     */
    fun recentActivity(
        sessions: List<StudySessionRecord>,
        days: Int = 14,
        nowMs: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault(),
    ): List<DayActivity> {
        val count = days.coerceIn(1, 60)
        val todayStart = startOfDay(nowMs, timeZone)
        val starts = LongArray(count)
        var cursor = todayStart
        for (i in count - 1 downTo 0) {
            starts[i] = cursor
            cursor = previousDayStart(cursor, timeZone)
        }
        if (sessions.isEmpty()) {
            return List(count) { i -> DayActivity(starts[i], 0L, i == count - 1) }
        }
        val seconds = LongArray(count)
        val todayIndex = count - 1
        for (session in sessions) {
            val duration = durationOf(session, nowMs)
            if (duration <= 0L) continue
            val startDay = startOfDay(session.startedAt, timeZone)
            var idx = -1
            for (i in 0 until count) {
                if (starts[i] == startDay) {
                    idx = i
                    break
                }
            }
            if (idx < 0) continue
            if (idx == todayIndex) {
                seconds[todayIndex] += duration
                continue
            }
            val todayPart = if (session.endedAt == null && session.startedAt < todayStart) {
                ((nowMs - todayStart) / 1000L).coerceAtLeast(0L).coerceAtMost(duration)
            } else 0L
            seconds[idx] += (duration - todayPart).coerceAtLeast(0L)
            if (todayPart > 0L) seconds[todayIndex] += todayPart
        }
        return List(count) { i -> DayActivity(starts[i], seconds[i], i == todayIndex) }
    }

    /** Fraction (0..1) of today's study goal completed. Invalid goals fall back to the default 20 min. */
    fun dailyGoalProgress(stats: StudyStatistics, goalMinutes: Int): Float {
        val target = goalMinutes.takeIf { it > 0 }?.coerceAtMost(24 * 60) ?: 20
        return (stats.todaySeconds.toFloat() / (target * 60f)).coerceIn(0f, 1f)
    }

    /** Whole minutes remaining to reach today's goal (0 when already met). */
    fun remainingGoalMinutes(stats: StudyStatistics, goalMinutes: Int): Int {
        val target = goalMinutes.takeIf { it > 0 }?.coerceAtMost(24 * 60) ?: 20
        val remainingSeconds = (target * 60L - stats.todaySeconds).coerceAtLeast(0L)
        return ((remainingSeconds + 59L) / 60L).toInt()
    }
}

/** Pure, locale-independent study-workspace search used by the dashboard tabs. */
object StudyFilters {
    private fun q(query: String): String = query.trim().lowercase(Locale.ROOT)

    private fun contains(text: String?, needle: String): Boolean =
        !text.isNullOrEmpty() && text.lowercase(Locale.ROOT).contains(needle)

    fun notes(notes: List<StudyNote>, query: String, documentId: String? = null): List<StudyNote> {
        val needle = q(query)
        return notes.filter { n ->
            (documentId == null || n.documentId == documentId) && (
                needle.isEmpty() || contains(n.title, needle) || contains(n.body, needle) ||
                    contains(n.chapter, needle) || n.tags.any { contains(it, needle) }
                )
        }
    }

    fun flashcards(cards: List<Flashcard>, query: String, documentId: String? = null): List<Flashcard> {
        val needle = q(query)
        return cards.filter { c ->
            (documentId == null || c.documentId == documentId) && (
                needle.isEmpty() || contains(c.front, needle) || contains(c.back, needle) ||
                    c.tags.any { contains(it, needle) }
                )
        }
    }

    fun highlights(
        highlights: List<dev.pumpkinlabs.pulp.core.common.model.AnnotationSummary>,
        query: String,
        documentId: String? = null,
    ): List<dev.pumpkinlabs.pulp.core.common.model.AnnotationSummary> {
        val needle = q(query)
        return highlights.filter { h ->
            (documentId == null || h.documentId == documentId) && (
                needle.isEmpty() || contains(h.text, needle) || contains(h.type.name, needle)
                )
        }
    }

    fun snippets(
        snippets: List<dev.pumpkinlabs.pulp.core.common.model.TextSnippet>,
        query: String,
        documentId: String? = null,
    ): List<dev.pumpkinlabs.pulp.core.common.model.TextSnippet> {
        val needle = q(query)
        return snippets.filter { s ->
            (documentId == null || s.documentId == documentId) && (needle.isEmpty() || contains(s.text, needle))
        }
    }

    fun bookmarks(
        bookmarks: List<dev.pumpkinlabs.pulp.core.common.model.Bookmark>,
        query: String,
        documentId: String? = null,
    ): List<dev.pumpkinlabs.pulp.core.common.model.Bookmark> {
        val needle = q(query)
        return bookmarks.filter { b ->
            (documentId == null || b.documentId == documentId) && (
                needle.isEmpty() || contains(b.label, needle) || contains(b.kind.name, needle) ||
                    contains((b.pageIndex + 1).toString(), needle)
                )
        }
    }
}

/** Pure CSV formatter for portable flashcard export (spreadsheet/Anki-friendly, RFC-4180 quoting). */
object FlashcardCsvExport {
    fun build(flashcards: List<Flashcard>, titleFor: (String?) -> String): String {
        val out = StringBuilder()
        out.append("Front,Back,Tags,Document,Page,DueEpochMs,IntervalDays,Reviews\n")
        for (card in flashcards) {
            out.append(csv(card.front)).append(',')
            out.append(csv(card.back)).append(',')
            out.append(csv(card.tags.joinToString(" ") { it.trim() })).append(',')
            out.append(csv(titleFor(card.documentId))).append(',')
            out.append(card.pageIndex?.let { (it + 1).toString() }.orEmpty()).append(',')
            out.append(card.dueAt).append(',')
            out.append(card.intervalDays).append(',')
            out.append(card.reviews).append('\n')
        }
        return out.toString()
    }

    private fun csv(value: String): String {
        val clean = value.replace("\r\n", "\n").replace('\r', '\n').trim()
        val needsQuotes = clean.any { it == ',' || it == '"' || it == '\n' }
        return if (needsQuotes) "\"" + clean.replace("\"", "\"\"") + "\"" else clean
    }
}

/** Pure offline Markdown formatter for exporting the study workspace via Android's share sheet. */
object StudyExport {
    fun buildMarkdown(
        notes: List<StudyNote>,
        flashcards: List<Flashcard>,
        snippets: List<TextSnippet>,
        highlights: List<AnnotationSummary>,
        bookmarks: List<Bookmark>,
        titleFor: (String?) -> String,
    ): String {
        val out = StringBuilder()
        out.append("# Pulp study export\n")
        val total = notes.size + flashcards.size + snippets.size + highlights.size + bookmarks.size
        if (total == 0) {
            out.append("\n_No study items yet._\n")
            return out.toString()
        }
        fun section(title: String, count: Int, block: () -> Unit) {
            if (count == 0) return
            out.append("\n## ").append(title).append(" (").append(count).append(")\n")
            block()
        }
        section("Notes", notes.size) {
            notes.forEach { note ->
                out.append("\n### ").append(note.title.ifBlank { "Untitled note" }).append("\n")
                val meta = buildList {
                    add(titleFor(note.documentId))
                    note.pageIndex?.let { add("Page ${it + 1}") }
                    if (note.chapter.isNotBlank()) add(note.chapter)
                }.joinToString(" · ")
                out.append("_").append(meta).append("_\n\n")
                if (note.body.isNotBlank()) out.append(note.body.trim()).append("\n")
                if (note.tags.isNotEmpty()) out.append("\nTags: ").append(note.tags.joinToString(" ") { "#$it" }).append("\n")
            }
        }
        section("Flashcards", flashcards.size) {
            flashcards.forEach { card ->
                out.append("\n**Q:** ").append(card.front.trim()).append("\n")
                out.append("**A:** ").append(card.back.trim().ifBlank { "—" }).append("\n")
                out.append("_").append(titleFor(card.documentId)).append(" · ")
                    .append(card.pageIndex?.let { "Page ${it + 1} · " } ?: "")
                    .append(card.reviews).append(" reviews_\n")
            }
        }
        section("Snippets", snippets.size) {
            snippets.forEach { snippet ->
                out.append("\n> ").append(snippet.text.trim().replace("\n", "\n> ")).append("\n")
                out.append("> — ").append(titleFor(snippet.documentId)).append(", Page ").append(snippet.pageIndex + 1).append("\n")
            }
        }
        section("Highlights", highlights.size) {
            highlights.forEach { highlight ->
                out.append("\n- ").append(highlight.text.trim().ifBlank { "(no text)" }).append(" — ")
                    .append(titleFor(highlight.documentId)).append(", Page ").append(highlight.pageIndex + 1).append("\n")
            }
        }
        section("Bookmarks", bookmarks.size) {
            bookmarks.forEach { bookmark ->
                out.append("\n- ").append(bookmark.label.ifBlank { if (bookmark.kind == BookmarkKind.IMPORTANT_PAGE) "Important page" else "Bookmark" })
                    .append(" — ").append(titleFor(bookmark.documentId)).append(", Page ").append(bookmark.pageIndex + 1).append("\n")
            }
        }
        out.append("\n---\n_Exported locally from Pulp. No data left this device._\n")
        return out.toString()
    }
}
