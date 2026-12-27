package io.github.granuch.tomesmith.stats

import io.github.granuch.tomesmith.book.BookFormat
import io.github.granuch.tomesmith.data.BookFinishEntity
import io.github.granuch.tomesmith.data.BookStatus
import io.github.granuch.tomesmith.data.LibraryBook
import io.github.granuch.tomesmith.data.ReadTime
import io.github.granuch.tomesmith.data.SessionTime
import io.github.granuch.tomesmith.data.VersionFacts
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.Month
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class YearInBooksTest {
    private val books = (1L..4L).map { LibraryBook(it, "Book $it", null, null, BookFormat.FB2, BookStatus.FINISHED, 0, null, null, null) }

    private fun at(date: String, hour: Int) = LocalDate.parse(date).atTime(hour, 0).toInstant(ZoneOffset.UTC).toEpochMilli()

    private fun read(book: Long, date: String, minutes: Int, hour: Int = 12) = ReadTime(book, "UTC", at(date, hour), minutes * 60_000L)

    private fun finish(book: Long, date: String, yearOnly: Boolean = false) = BookFinishEntity(0, book, at(date, 12), "UTC", yearOnly)

    private fun minutes(ms: Long) = (ms / 60_000).toInt()

    @Test fun aBookHasTheTimeSinceItWasReadBefore() {
        val history = History(
            listOf(read(1, "2025-12-30", 40), read(1, "2026-01-02", 20), read(1, "2026-05-01", 5), read(2, "2026-02-01", 7)), books, emptyList(),
            finishes = listOf(finish(1, "2026-01-02"), finish(1, "2026-05-02"), finish(3, "2025-06-01")),
        )
        val year = history.inBooks(2026, emptyMap(), emptyList())
        assertEquals("What was read before New Year belongs to the book too", listOf(1L to 60, 1L to 5), year.books.map { it.book.id to minutes(it.readMs) })
        assertEquals("But not to the year", 32, minutes(year.readMs))
        assertEquals(3, year.readingDays)
        assertEquals("The year before is the first one", null, year.since)
    }

    @Test fun whatWasReadInAnOlderVersionBelongsToTheBook() {
        fun version(id: Long, at: Long) = VersionFacts(id, BookFormat.FB2, "The Road", "Anna", null, "x", at)
        val history = History(
            listOf(read(1, "2026-12-22", 60), read(2, "2026-12-26", 30), read(3, "2026-12-26", 80)), books,
            listOf(SessionTime(1, 1, "UTC", at("2026-12-22", 12), 60 * 60_000L)), finishes = listOf(finish(2, "2026-12-26")),
            // The newest one was never opened, and the statistics know nothing of it.
            versions = listOf(version(1, 0), version(2, 10), version(9, 20)),
        )
        val year = history.inBooks(2026, emptyMap(), emptyList())
        assertEquals(listOf(2L to 90), year.books.map { it.book.id to minutes(it.readMs) })
        assertEquals(2L to 90, year.most?.let { it.book.id to minutes(it.readMs) })
        assertEquals("A session can still be found by its own number", 1L to 2L, year.longest?.let { it.id to it.book.id })
        assertEquals("Nothing is lost or counted twice", 170, minutes(history.totalMs))
    }

    @Test fun aBookWithoutADayStandsAtTheEndOfItsYearAndNowhereElse() {
        val finishes = listOf(finish(2, "2026-07-01", yearOnly = true), finish(1, "2026-11-05"), finish(3, "2019-07-01", yearOnly = true))
        val history = History(listOf(read(1, "2026-11-05", 10), read(2, "2026-12-01", 30)), books, emptyList(), finishes = finishes)
        assertEquals(listOf(Triple(1L, false, 10), Triple(2L, true, 30)), history.inBooks(2026, emptyMap(), emptyList()).books.map { Triple(it.book.id, it.yearOnly, minutes(it.readMs)) })
        val today = LocalDate.of(2026, 12, 26)
        fun of(span: Span, date: LocalDate) = history.statistics(periodOf(span, date, DayOfWeek.MONDAY), today)
        assertEquals("Not in the month that stands for the year", emptyList<Any>(), of(Span.MONTH, LocalDate.of(2026, 7, 10)).finished)
        assertEquals(listOf(1L, 2L), of(Span.YEAR, today).finished.map { it.book.id })
        assertEquals("Months go back to the first day only", LocalDate.of(2026, 11, 5), history.firstDay)
        assertFalse(of(Span.MONTH, LocalDate.of(2026, 11, 5)).hasEarlier)
        assertTrue("But the year 2019 can be reached", of(Span.YEAR, today).hasEarlier)
        assertFalse(of(Span.YEAR, LocalDate.of(2019, 5, 5)).hasEarlier)
    }

    @Test fun theYearInShort() {
        val history = History(
            listOf(read(1, "2026-12-22", 30, hour = 22), read(2, "2026-12-23", 50, hour = 9), read(1, "2026-12-24", 40, hour = 22), read(3, "2026-11-30", 60, hour = 8)), books,
            listOf(SessionTime(1, 1, "UTC", at("2026-12-22", 22), 30 * 60_000L), SessionTime(2, 3, "UTC", at("2026-11-30", 8), 60 * 60_000L)),
            finishes = listOf(finish(1, "2026-12-24"), finish(2, "2026-12-23"), finish(4, "2026-07-01", yearOnly = true)),
        )
        val year = history.inBooks(2026, mapOf(1L to 9, 2L to 7, 4L to 9, 3L to 10), listOf("2026-01-01", "2026-12-24", "2025-12-31").map(LocalDate::parse))
        assertEquals(1L to 70, year.most?.let { it.book.id to minutes(it.readMs) })
        assertEquals(2L, year.longest?.id)
        assertEquals(Month.DECEMBER to 120, year.month to minutes(year.monthMs))
        assertEquals(22, year.hour)
        assertEquals("Only finished books, and all with the same rating", listOf(1L, 4L), year.best.map { it.book.id })
        assertEquals(2, year.quotes)
        assertEquals(LocalDate.of(2026, 11, 30), year.since)
    }

    @Test fun whatIsNotKnownIsNotSaid() {
        val history = History(listOf(read(1, "2026-12-22", 30)), books, emptyList(), finishes = listOf(finish(3, "2019-07-01", yearOnly = true)))
        val year = history.inBooks(2019, emptyMap(), emptyList())
        assertEquals(listOf(3L), year.books.map { it.book.id })
        assertEquals(listOf(null, null, null, null, null), listOf(year.most, year.longest, year.month, year.hour, year.since))
        assertEquals(0L to emptyList<YearBook>(), year.readMs to year.best)
        assertNull(year.books.single().rating)
    }
}
