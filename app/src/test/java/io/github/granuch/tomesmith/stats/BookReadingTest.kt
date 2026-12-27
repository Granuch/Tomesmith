package io.github.granuch.tomesmith.stats

import io.github.granuch.tomesmith.data.ReadPage
import java.time.LocalDateTime
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BookReadingTest {
    private fun at(time: String) = LocalDateTime.parse("2026-12-$time").toInstant(ZoneOffset.UTC).toEpochMilli()

    private fun page(time: String, minutes: Double, from: Int, to: Int, zone: String = "UTC") = ReadPage(at(time), zone, (minutes * 60_000).toLong(), from, to)

    @Test fun aBookThatWasReadHereIsWhole() {
        // The second half was read in a newer version, which begins a little earlier.
        val pages = listOf(page("22T20:00", 30.0, 0, 600), page("24T20:00", 20.0, 580, 970))
        assertEquals(BookReading(50 * 60_000L, 2, whole = true), readingOf(pages, until = 1000))
    }

    @Test fun aPartThatWasReadSomewhereElseIsNotKeptSecret() {
        val half = listOf(page("22T20:00", 30.0, 500, 1000))
        assertEquals(false, readingOf(half, until = 1000)?.whole)
        // The same page again covers nothing new, and what comes after the place in the book does not help either.
        assertEquals(false, readingOf(half + page("23T20:00", 30.0, 500, 1000), until = 1000)?.whole)
        assertEquals(false, readingOf(half, until = 600)?.whole)
        assertEquals("Up to here everything was read", true, readingOf(listOf(page("22T20:00", 30.0, 0, 300)), until = 300)?.whole)
    }

    @Test fun withoutAPlaceNobodyKnowsWhetherItIsWhole() = assertEquals(false, readingOf(listOf(page("22T20:00", 30.0, 0, 300)), until = null)?.whole)

    @Test fun aGlanceIsNoReadingDay() {
        val pages = listOf(page("22T20:00", 30.0, 0, 500), page("23T20:00", 0.5, 500, 510), page("24T20:00", 0.5, 500, 600), page("24T21:00", 0.5, 600, 700))
        assertEquals(2, readingOf(pages, until = 700)?.days)
        assertNull("Less than a minute says nothing", readingOf(listOf(page("22T20:00", 0.9, 0, 100)), until = 100))
        assertNull(readingOf(emptyList(), until = 1000))
        assertEquals("The day belongs to the place where it was read", 1, readingOf(listOf(page("22T21:00", 5.0, 0, 100, "Europe/Kyiv"), page("22T22:30", 5.0, 100, 200, "UTC")), until = 200)?.days)
        assertEquals(2, readingOf(listOf(page("22T21:00", 5.0, 0, 100, "Europe/Kyiv"), page("22T22:30", 5.0, 100, 200, "Europe/Kyiv")), until = 200)?.days)
    }

    @Test fun theLastReadingBeginsAfterTheOneBefore() {
        val first = page("01T20:00", 60.0, 0, 1000)
        val again = page("20T20:00", 40.0, 0, 1000)
        fun minutes(vararg finishes: String, pages: List<ReadPage> = listOf(first, again), length: Int = 1000) = lastReading(BookPages(pages, finishes.map(::at)), length).sumOf { it.readMs } / 60_000
        assertEquals(40, minutes("01T21:00", "20T21:00"))
        assertEquals("The last page was turned, but that is not written down yet", 40, minutes("01T21:00"))
        assertEquals("Read only once", 60, minutes("01T21:00", pages = listOf(first)))
        val glance = page("21T20:00", 2.0, 900, 1000)
        assertEquals("Only the end was read once more", 42, minutes("01T21:00", "20T21:00", "21T21:00", pages = listOf(first, again, glance)))
        val added = page("20T20:00", 70.0, 1000, 2200)
        assertEquals("A newer version has more chapters", 130, minutes("01T21:00", "20T21:00", pages = listOf(first, added), length = 2200))
        val end = page("01T20:00", 5.0, 900, 1000)
        assertEquals("The rest was read somewhere else before", 40, minutes("01T21:00", "20T21:00", pages = listOf(end, again)))
    }
}
