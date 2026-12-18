package dev.pumpkinlabs.pulp.core.common.study

import dev.pumpkinlabs.pulp.core.common.model.Flashcard
import dev.pumpkinlabs.pulp.core.common.model.FlashcardRating
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FlashcardSchedulerTest {
    private val now = 1_700_000_000_000L
    private val card = Flashcard(id = "c", front = "Q", back = "A", createdAt = 1L, updatedAt = 1L, dueAt = 1L)

    @Test
    fun goodFirstReviewSchedulesOneDay() {
        val next = FlashcardScheduler.review(card, FlashcardRating.GOOD, now)
        assertEquals(1f, next.intervalDays, 0f)
        assertEquals(now + FlashcardScheduler.DAY_MS, next.dueAt)
        assertEquals(1, next.reviews)
        assertEquals(now, next.lastReviewedAt)
    }

    @Test
    fun easyFirstReviewSchedulesFourDaysAndIncreasesEase() {
        val next = FlashcardScheduler.review(card, FlashcardRating.EASY, now)
        assertEquals(4f, next.intervalDays, 0f)
        assertEquals(2.65f, next.ease, 0.001f)
        assertEquals(now + 4 * FlashcardScheduler.DAY_MS, next.dueAt)
    }

    @Test
    fun againRequeuesSoonAndCountsLapse() {
        val learned = card.copy(reviews = 3, intervalDays = 10f, ease = 2.5f)
        val next = FlashcardScheduler.review(learned, FlashcardRating.AGAIN, now)
        assertEquals(0f, next.intervalDays, 0f)
        assertEquals(now + FlashcardScheduler.RELEARN_MS, next.dueAt)
        assertEquals(1, next.lapses)
        assertEquals(2.3f, next.ease, 0.001f)
    }

    @Test
    fun hardIncreasesIntervalGentlyAndNeverDropsBelowOne() {
        val learned = card.copy(reviews = 2, intervalDays = 4f, ease = 2.5f)
        val next = FlashcardScheduler.review(learned, FlashcardRating.HARD, now)
        assertEquals(5f, next.intervalDays, 0f)
        assertEquals(2.35f, next.ease, 0.001f)
        val relearn = card.copy(reviews = 1, intervalDays = 0f)
        assertEquals(1f, FlashcardScheduler.review(relearn, FlashcardRating.HARD, now).intervalDays, 0f)
    }

    @Test
    fun easeAndIntervalsStayWithinBounds() {
        var c = card
        repeat(30) { c = FlashcardScheduler.review(c, FlashcardRating.AGAIN, now) }
        assertEquals(1.3f, c.ease, 0.001f)
        var e = card
        repeat(30) { e = FlashcardScheduler.review(e, FlashcardRating.EASY, now) }
        assertEquals(3.2f, e.ease, 0.001f)
        assertTrue(e.intervalDays > 100f)
    }

    @Test
    fun dueSelectionSortsByDueTime() {
        val due1 = card.copy(id = "b", dueAt = now - 10)
        val due2 = card.copy(id = "a", dueAt = now - 20)
        val future = card.copy(id = "c", dueAt = now + 1000)
        assertTrue(FlashcardScheduler.isDue(due1, now))
        assertFalse(FlashcardScheduler.isDue(future, now))
        assertEquals(listOf("a", "b"), FlashcardScheduler.dueCards(listOf(due1, future, due2), now).map { it.id })
    }

    @Test
    fun nextIntervalLabels() {
        assertEquals("10m", FlashcardScheduler.nextIntervalLabel(card, FlashcardRating.AGAIN, now))
        assertEquals("1d", FlashcardScheduler.nextIntervalLabel(card, FlashcardRating.GOOD, now))
        assertEquals("4d", FlashcardScheduler.nextIntervalLabel(card, FlashcardRating.EASY, now))
    }
}
