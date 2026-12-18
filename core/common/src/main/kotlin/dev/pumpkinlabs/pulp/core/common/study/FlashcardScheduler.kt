package dev.pumpkinlabs.pulp.core.common.study

import dev.pumpkinlabs.pulp.core.common.model.Flashcard
import dev.pumpkinlabs.pulp.core.common.model.FlashcardRating
import kotlin.math.max
import kotlin.math.roundToInt

/** Lightweight spaced-repetition scheduler. Intervals are in days; AGAIN re-queues in 10 minutes. */
object FlashcardScheduler {
    const val DAY_MS = 24L * 60L * 60L * 1000L
    const val RELEARN_MS = 10L * 60L * 1000L

    fun review(card: Flashcard, rating: FlashcardRating, nowMs: Long): Flashcard {
        val reviews = card.reviews + 1
        val base = card.copy(reviews = reviews, lastReviewedAt = nowMs, updatedAt = nowMs)
        return when (rating) {
            FlashcardRating.AGAIN -> base.copy(
                lapses = card.lapses + 1,
                ease = (card.ease - 0.2f).coerceAtLeast(1.3f),
                intervalDays = 0f,
                dueAt = nowMs + RELEARN_MS,
            )
            FlashcardRating.HARD -> {
                val interval = if (card.reviews == 0) 1f else max(1f, (card.intervalDays * 1.2f).roundToInt().toFloat())
                base.copy(
                    ease = (card.ease - 0.15f).coerceAtLeast(1.3f),
                    intervalDays = interval,
                    dueAt = nowMs + (interval * DAY_MS).toLong(),
                )
            }
            FlashcardRating.GOOD -> {
                val interval = when {
                    card.reviews == 0 || card.intervalDays < 1f -> 1f
                    else -> max(card.intervalDays + 1f, (card.intervalDays * card.ease).roundToInt().toFloat())
                }
                base.copy(intervalDays = interval, dueAt = nowMs + (interval * DAY_MS).toLong())
            }
            FlashcardRating.EASY -> {
                val interval = if (card.reviews == 0 || card.intervalDays < 1f) {
                    4f
                } else {
                    max(card.intervalDays + 1f, (card.intervalDays * card.ease * 1.3f).roundToInt().toFloat())
                }
                base.copy(
                    ease = (card.ease + 0.15f).coerceAtMost(3.2f),
                    intervalDays = interval,
                    dueAt = nowMs + (interval * DAY_MS).toLong(),
                )
            }
        }
    }

    fun isDue(card: Flashcard, nowMs: Long): Boolean = card.dueAt <= nowMs

    fun dueCards(cards: List<Flashcard>, nowMs: Long): List<Flashcard> =
        cards.filter { isDue(it, nowMs) }.sortedWith(compareBy<Flashcard> { it.dueAt }.thenBy { it.createdAt })

    fun nextIntervalLabel(card: Flashcard, rating: FlashcardRating, nowMs: Long): String {
        val next = review(card, rating, nowMs)
        val delta = next.dueAt - nowMs
        return when {
            delta < 60L * 60L * 1000L -> "${(delta / 60000L).coerceAtLeast(1)}m"
            delta < DAY_MS -> "${delta / (60L * 60L * 1000L)}h"
            else -> "${(delta.toFloat() / DAY_MS).roundToInt()}d"
        }
    }
}
