package io.github.granuch.tomesmith.library

import io.github.granuch.tomesmith.book.BookFormat
import io.github.granuch.tomesmith.data.BookStatus
import io.github.granuch.tomesmith.data.LibraryBook
import io.github.granuch.tomesmith.data.WordEntity
import io.github.granuch.tomesmith.data.WordReviewEntity
import io.github.granuch.tomesmith.settings.RepetitionSettings
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RepetitionTest {
    private val zone = ZoneId.of("Europe/Kyiv")
    private fun at(text: String) = LocalDateTime.parse(text).atZone(zone).toInstant().toEpochMilli()
    private fun day(review: WordReviewEntity) = java.time.Instant.ofEpochMilli(review.dueAt).atZone(zone).toLocalDate()

    /** The days of the next repetitions when the user answers [answers] on every day that a word comes. */
    private fun days(vararg answers: Recall): List<LocalDate> {
        var now = at("2026-12-31T21:30")
        var review: WordReviewEntity? = null
        return answers.map { answer ->
            review = nextReview(7, review, answer, now, zone)
            now = review!!.dueAt + 20 * 3_600_000L
            day(review!!)
        }
    }

    @Test
    fun knownWordsComeLaterAndLater() {
        val days = days(Recall.KNOW, Recall.KNOW, Recall.KNOW, Recall.KNOW)
        assertEquals(LocalDate.parse("2027-01-01"), days[0])
        assertEquals("Four days after that", LocalDate.parse("2027-01-05"), days[1])
        assertEquals("Then two and a half times as long", LocalDate.parse("2027-01-15"), days[2])
        assertEquals(LocalDate.parse("2027-02-09"), days[3])
    }

    @Test
    fun aForgottenWordComesAgainAtOnceAndStartsAnew() {
        val now = at("2026-12-31T21:30")
        val known = nextReview(7, nextReview(7, null, Recall.KNOW, now, zone), Recall.KNOW, now, zone)
        val forgotten = nextReview(7, known, Recall.FORGOT, now, zone)
        assertEquals(now, forgotten.dueAt)
        assertTrue(isDue(forgotten, now, zone))
        assertEquals(0, forgotten.reps)
        assertEquals(1, forgotten.lapses)
        assertEquals("Harder from now on", 2300, forgotten.ease)
        assertEquals("Then from the beginning", 1, nextReview(7, forgotten, Recall.KNOW, now, zone).intervalDays)
        assertEquals("A new word that is not known yet is no lapse", 0, nextReview(7, null, Recall.FORGOT, now, zone).lapses)
    }

    @Test
    fun hardGrowsSlowly() {
        val days = days(Recall.KNOW, Recall.KNOW, Recall.HARD)
        assertEquals("4 days times 1.2", LocalDate.parse("2027-01-10"), days[2])
        assertEquals("A new word that is hard comes tomorrow", 1, nextReview(7, null, Recall.HARD, at("2026-12-31T10:00"), zone).intervalDays)
        var review: WordReviewEntity? = null
        repeat(20) { review = nextReview(7, review, Recall.FORGOT, at("2026-12-31T10:00"), zone) }
        assertEquals("Never below 1.3", 1300, review!!.ease)
    }

    private val now = at("2027-01-10T20:00")
    private val book = LibraryBook(7, "Treasure Island", "Robert Louis Stevenson", null, BookFormat.FB2, BookStatus.READING, 0, 0, 100, 0)
    private fun word(id: Long, createdAt: Long = id) = BookWord(WordEntity(id, 7, "word $id", null, "A word.", 2, 4, 0, 0, null, null, createdAt), book, true)
    private fun review(id: Long, due: String, lapses: Int = 0, first: String? = null) = WordReviewEntity(id, at(due), 4, 2500, 2, lapses, 0, first?.let(::at))
    private fun ids(set: RepeatSet, words: List<BookWord>, reviews: List<WordReviewEntity>, perDay: Int? = null, now: Long = this.now) =
        wordsToRepeat(set, words, reviews.associateBy { it.wordId }, perDay, now, zone).map { it.word.id }

    /** New: 5, 3 and 4, kept in this order. Today: 2 and 1. Later: 7 and 6. */
    private val words = listOf(word(1), word(2), word(3, 31), word(4, 32), word(5, 30), word(6), word(7))
    private val reviews = listOf(review(1, "2027-01-10T00:00"), review(2, "2027-01-08T00:00", lapses = 1), review(6, "2027-02-01T00:00", lapses = 2), review(7, "2027-01-11T00:00"))

    @Test
    fun everySetHasItsWordsInTurn() {
        assertEquals("Those of today before the new ones", listOf(2L, 1, 5, 3), ids(RepeatSet.TODAY, words, reviews, perDay = 2))
        assertEquals("Without new ones", listOf(2L, 1), ids(RepeatSet.TODAY, words, reviews, perDay = 0))
        assertEquals("Without a limit", listOf(2L, 1, 5, 3, 4), ids(RepeatSet.TODAY, words, reviews, perDay = null))
        assertEquals("The number a day is only for today", listOf(2L, 1, 5, 3, 4), ids(RepeatSet.WAITING, words, reviews, perDay = 2))
        assertEquals(listOf(5L, 3, 4), ids(RepeatSet.NEW, words, reviews, perDay = 2))
        assertEquals("Also before their day", listOf(2L, 6), ids(RepeatSet.FORGOTTEN, words, reviews))
        assertEquals("The rest at the end, the nearest day first", listOf(2L, 1, 5, 3, 4, 7, 6), ids(RepeatSet.ALL, words, reviews, perDay = 0))
    }

    @Test
    fun theNewWordsOfADayAreCountedTogether() {
        val begun = reviews + review(3, "2027-01-11T00:00", first = "2027-01-10T00:10") + review(20, "2027-01-11T00:00", first = "2027-01-10T09:00") + review(21, "2027-01-11T00:00", first = "2027-01-09T23:50")
        assertEquals("One of these words and one of another book were new today", listOf(2L, 1, 5), ids(RepeatSet.TODAY, words, begun, perDay = 3))
        assertEquals("More than the number were repeated in another set", listOf(2L, 1), ids(RepeatSet.TODAY, words, begun, perDay = 1))
        assertEquals("After midnight it begins anew", listOf(5L, 4), ids(RepeatSet.TODAY, words, begun, perDay = 3, now = at("2027-01-11T00:05")).filter { it == 5L || it == 4L })
    }

    @Test
    fun theFirstAnswerIsRemembered() {
        val first = nextReview(7, null, Recall.KNOW, now, zone)
        assertEquals(now, first.firstAt)
        for (answer in Recall.entries) assertEquals(now, nextReview(7, first, answer, now + 86_400_000, zone).firstAt)
        assertEquals("Nobody knows when a word of 0.12.1 was new", null, nextReview(1, reviews[0], Recall.KNOW, now, zone).firstAt)
    }

    @Test
    fun beforeItsDayOnlyForgettingChangesAWord() {
        val later = review(6, "2027-02-01T00:00")
        assertEquals(null, reviewAfter(6, later, Recall.KNOW, now, zone))
        assertEquals(null, reviewAfter(6, later, Recall.HARD, now, zone))
        val forgotten = reviewAfter(6, later, Recall.FORGOT, now, zone)!!
        assertEquals(listOf(now, 0L, 1L), listOf(forgotten.dueAt, forgotten.reps.toLong(), forgotten.lapses.toLong()))
        assertEquals("Then it begins anew", 1, reviewAfter(6, forgotten, Recall.KNOW, now, zone)!!.intervalDays)
        assertEquals("On its day every answer counts", 10, reviewAfter(1, reviews[0], Recall.KNOW, now, zone)!!.intervalDays)
        assertEquals("A new word has no day yet", 1, reviewAfter(9, null, Recall.KNOW, now, zone)!!.intervalDays)
    }

    @Test
    fun theListTellsWhatWaits() {
        fun waiting(perDay: Int?, words: List<BookWord> = this.words) = waitingWords(words, WordsState(words, reviews.associateBy { it.wordId }, RepetitionSettings(perDay)), now, zone)
        val today = waiting(2)
        assertEquals(listOf(2, 2, 3, 4, 7), listOf(today.due, today.newToday, today.new, today.count(RepeatSet.TODAY), today.count(RepeatSet.ALL)))
        val tomorrow = LocalDate.parse("2027-01-11")
        assertEquals("Only new ones, and none for today", tomorrow to true, waiting(5, listOf(word(6), word(9))).let { it.next to it.nextIsTomorrow })
        assertEquals("No new ones are wanted", LocalDate.parse("2027-02-01") to false, waiting(0, listOf(word(6), word(9))).let { it.next to it.nextIsTomorrow })
        assertEquals("Nothing ever comes", null, waiting(0, listOf(word(9))).next)
    }

    @Test
    fun aWordComesOnItsDay() {
        val review = nextReview(7, null, Recall.KNOW, at("2026-12-31T23:50"), zone)
        assertEquals("In the morning of the next day", at("2027-01-01T00:00"), review.dueAt)
        assertFalse(isDue(review, at("2026-12-31T23:59"), zone))
        assertTrue(isDue(review, at("2027-01-01T08:00"), zone))
        assertTrue("A day that has gone counts too", isDue(review, at("2027-01-09T08:00"), zone))
        assertTrue("New", isDue(null, at("2027-01-01T08:00"), zone))
        var long: WordReviewEntity? = null
        repeat(12) { long = nextReview(7, long, Recall.KNOW, at("2026-12-31T10:00"), zone) }
        assertEquals("Not more than half a year", 180, long!!.intervalDays)
    }
}
