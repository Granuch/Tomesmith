package io.github.granuch.tomesmith.library

import io.github.granuch.tomesmith.data.WordReviewEntity
import java.time.Instant
import java.time.ZoneId
import kotlin.math.max
import kotlin.math.roundToInt

/** What the user says about a word after seeing its meaning. */
enum class Recall { FORGOT, HARD, KNOW }

/** Which words are repeated: those of today, everything that waits, only new ones, those that were known and forgotten, or all. */
enum class RepeatSet { TODAY, WAITING, NEW, FORGOTTEN, ALL }

/**
 * The words of [set] among [words], in turn: first those whose day has come, the longest waiting first, then the new
 * ones in the order in which they were kept, then the rest. [reviews] are those of all words, because the new words of
 * a day are counted together, wherever they were repeated. [perDay] is null for no limit.
 */
fun wordsToRepeat(set: RepeatSet, words: List<BookWord>, reviews: Map<Long, WordReviewEntity>, perDay: Int?, now: Long, zone: ZoneId): List<BookWord> {
    val (before, unseen) = words.partition { it.word.id in reviews }
    val (due, later) = before.sortedBy { reviews.getValue(it.word.id).dueAt }.partition { isDue(reviews[it.word.id], now, zone) }
    val new = unseen.sortedBy { it.word.createdAt }
    return when (set) {
        RepeatSet.TODAY -> due + new.take(newWordsLeft(reviews.values, perDay, now, zone))
        RepeatSet.WAITING -> due + new
        RepeatSet.NEW -> new
        RepeatSet.FORGOTTEN -> (due + later).filter { reviews.getValue(it.word.id).lapses > 0 }
        RepeatSet.ALL -> due + new + later
    }
}

/** How many new words may still come today. */
private fun newWordsLeft(reviews: Collection<WordReviewEntity>, perDay: Int?, now: Long, zone: ZoneId): Int {
    if (perDay == null) return Int.MAX_VALUE
    val today = dayOf(now, zone)
    return (perDay - reviews.count { it.firstAt != null && dayOf(it.firstAt, zone) == today }).coerceAtLeast(0)
}

private fun dayOf(time: Long, zone: ZoneId) = Instant.ofEpochMilli(time).atZone(zone).toLocalDate()

/**
 * What [answer] makes of [before], or null when it changes nothing: that a word is still known before its day says
 * little about how long it will stay. That it is forgotten says enough.
 */
fun reviewAfter(wordId: Long, before: WordReviewEntity?, answer: Recall, now: Long, zone: ZoneId): WordReviewEntity? =
    if (answer != Recall.FORGOT && !isDue(before, now, zone)) null else nextReview(wordId, before, answer, now, zone)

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
    val first = if (before == null) now else before.firstAt
    fun after(days: Int) = dayOf(now, zone).plusDays(days.toLong()).atStartOfDay(zone).toInstant().toEpochMilli()
    return when (answer) {
        Recall.FORGOT -> WordReviewEntity(wordId, now, 0, max(MIN_EASE, ease - 200), 0, lapses + (if (reps > 0) 1 else 0), now, first)
        Recall.HARD -> {
            val days = max(1, (interval * 1.2).roundToInt())
            WordReviewEntity(wordId, after(days), days, max(MIN_EASE, ease - 150), reps + 1, lapses, now, first)
        }
        Recall.KNOW -> {
            val days = when (reps) {
                0 -> 1
                1 -> 4
                else -> max(interval + 1, (interval * ease / 1000.0).roundToInt())
            }.coerceAtMost(MAX_DAYS)
            WordReviewEntity(wordId, after(days), days, ease, reps + 1, lapses, now, first)
        }
    }
}

/** Whether a word with [review] comes today: a new one does, and one whose day has come or gone. */
fun isDue(review: WordReviewEntity?, now: Long, zone: ZoneId): Boolean {
    if (review == null) return true
    val tomorrow = dayOf(now, zone).plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
    return review.dueAt < tomorrow
}

private const val START_EASE = 2500
private const val MIN_EASE = 1300

/** A word that is known for years needs no more than a look every few months. */
private const val MAX_DAYS = 180
