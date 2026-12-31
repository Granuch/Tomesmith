package io.github.granuch.tomesmith.library

import io.github.granuch.tomesmith.data.WordReviewEntity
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
