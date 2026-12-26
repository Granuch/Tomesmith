package io.github.granuch.tomesmith.stats

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ShelfTest {
    private val phone = 372f

    private fun widths(row: List<Float>) = row.sum() + SPINE_GAP * (row.size - 1)

    @Test fun everyBookHasItsPlaceAndNoShelfIsTooFull() {
        for (count in listOf(1, 2, 5, 6, 7, 12, 13, 24, 30, 31, 52, 100, 300)) for (width in listOf(280f, phone, 860f)) {
            val shelves = shelve(List(count) { 1 + it * 37L % 700 }, width)
            assertEquals("$count on $width", count, shelves.rows.sumOf { it.size })
            assertTrue("$count on $width", shelves.rows.all { it.isNotEmpty() && widths(it) <= width + 0.01f })
            assertTrue("$count on $width", shelves.rows.flatten().all { it in 20f..100f })
        }
    }

    @Test fun manyBooksStayInSight() {
        fun height(count: Int) = shelve(List(count) { 100L + it % 5 }, phone).let { it.rows.size to it.height * it.rows.size }
        assertEquals(1, height(5).first)
        assertEquals(2, height(10).first)
        assertEquals(3, height(24).first)
        assertTrue("A book for every week is about one screen: ${height(52)}", height(52).second <= 760)
    }

    @Test fun noBookStandsAlone() {
        for (count in 6..120) {
            val rows = shelve(List(count) { 60L + it * 53L % 640 }, phone).rows.map { widths(it) }
            assertTrue("$count: $rows", rows.min() > rows.max() * 0.6f)
        }
    }

    @Test fun moreTimeMakesABookThicker() {
        val (short, long, none) = shelve(listOf(100, 800, 0), phone).rows.single()
        assertTrue("$none < $short < $long", none < short && short < long)
        assertEquals("Without any time all are the same", 1, shelve(List(20) { 0 }, phone).rows.flatten().toSet().size)
        assertEquals(emptyList<Any>(), shelve(emptyList(), phone).rows)
    }
}
