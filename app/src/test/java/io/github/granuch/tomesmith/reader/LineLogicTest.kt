package io.github.granuch.tomesmith.reader

import io.github.granuch.tomesmith.data.ReadTime
import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LineLogicTest {
    private val number = PageNumber(3, 100, exact = true)

    /** A book of 100 pages with 1000 characters each. */
    private fun left(start: Int, end: Int, offset: Int = start) = pagesLeft(Place(offset, Page(start, start + 1_000)), end, 100_000, number, hasPages = false)

    @Test fun theChapterOfATextEndsAfterSomePages() {
        assertEquals(PagesLeft(4, exact = false), left(2_000, 7_000))
        assertEquals("A piece of a page is a page", PagesLeft(5, exact = false), left(2_000, 7_500))
        assertEquals(PagesLeft(1, exact = false), left(2_000, 3_005))
        assertEquals("It ends on this page", PagesLeft(0, exact = true), left(2_000, 3_000))
        assertEquals(PagesLeft(0, exact = true), left(2_000, 2_400))
    }

    @Test fun afterAJumpTheOldPageDoesNotCount() = assertEquals(PagesLeft(4, exact = false), left(50_000, 7_000, offset = 2_000))

    @Test fun withoutPagesThereIsNothingToSay() {
        assertNull(pagesLeft(Place(0, null), 5_000, 100_000, number, hasPages = false))
        assertNull(pagesLeft(Place(0, Page(0, 1_000)), 5_000, 100_000, null, hasPages = false))
    }

    @Test fun thePagesOfAPdfAreExact() {
        assertEquals(PagesLeft(4, exact = true), pagesLeft(Place(5, Page(5, 6)), 10, 40, null, hasPages = true))
        assertEquals(PagesLeft(0, exact = true), pagesLeft(Place(9, Page(9, 10)), 10, 40, null, hasPages = true))
    }

    @Test fun aDayBelongsToThePlaceWhereItWasRead() {
        fun time(at: String, zone: String, ms: Long) = ReadTime(1, zone, Instant.parse(at).toEpochMilli(), ms)
        val times = listOf(time("2026-12-26T21:45:00Z", "Europe/Kyiv", 1), time("2026-12-26T22:15:00Z", "Europe/Kyiv", 10), time("2026-12-27T10:00:00Z", "UTC", 100), time("2026-12-28T00:00:00Z", "UTC", 1_000))
        assertEquals(110, readOn(LocalDate.of(2026, 12, 27), times))
    }
}
