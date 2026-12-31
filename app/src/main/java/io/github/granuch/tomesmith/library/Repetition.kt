package io.github.granuch.tomesmith.library

import io.github.granuch.tomesmith.data.WordReviewEntity
import java.time.Instant
import java.time.ZoneId
import kotlin.math.max
import kotlin.math.roundToInt

/** What the user says about a word after seeing its meaning. */
enum class Recall { FORGOT, HARD, KNOW }

/**
 * The next repetition of [wordId] after [answer], in a simple form of SM-2, the method of Anki. [before] is null for a
 * new word. A forgotten word comes again in the same repetition, and the next days start from the beginning. The
 * pauses are whole days, so a word comes in the morning of its day, wherever the user is then.
 */
fun nextReview(wordId: Long, before: WordReviewEntity?, answer: Recall, now: Long, zone: ZoneId): WordReviewEntity {
    val ease = before?.ease ?: START_EASE
    val reps = before?.reps ?: 0
    val interval = before?.intervalDays ?: 0
    val lapses = before?.lapses ?: 0
    fun after(days: Int) = Instant.ofEpochMilli(now).atZone(zone).toLocalDate().plusDays(days.toLong()).atStartOfDay(zone).toInstant().toEpochMilli()
    return when (answer) {
        Recall.FORGOT -> WordReviewEntity(wordId, now, 0, max(MIN_EASE, ease - 200), 0, lapses + (if (reps > 0) 1 else 0), now)
        Recall.HARD -> {
            val days = max(1, (interval * 1.2).roundToInt())
            WordReviewEntity(wordId, after(days), days, max(MIN_EASE, ease - 150), reps + 1, lapses, now)
        }
        Recall.KNOW -> {
            val days = when (reps) {
                0 -> 1
                1 -> 4
                else -> max(interval + 1, (interval * ease / 1000.0).roundToInt())
            }.coerceAtMost(MAX_DAYS)
            WordReviewEntity(wordId, after(days), days, ease, reps + 1, lapses, now)
        }
    }
}

/** Whether a word with [review] comes today: a new one does, and one whose day has come or gone. */
fun isDue(review: WordReviewEntity?, now: Long, zone: ZoneId): Boolean {
    if (review == null) return true
    val tomorrow = Instant.ofEpochMilli(now).atZone(zone).toLocalDate().plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
    return review.dueAt < tomorrow
}

private const val START_EASE = 2500
private const val MIN_EASE = 1300

/** A word that is known for years needs no more than a look every few months. */
private const val MAX_DAYS = 180
