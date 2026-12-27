package io.github.granuch.tomesmith.reader

import io.github.granuch.tomesmith.data.ReadTime
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.ceil

/** How many pages follow in the chapter. In a text it is a guess, because only whole parts are counted there. */
data class PagesLeft(val pages: Int, val exact: Boolean)

/**
 * The pages after this one until the chapter with [place] ends at [end]. [number] is the page of a text, and null in a
 * book that [hasPages], where every page is one character. Null while nobody can say.
 */
fun pagesLeft(place: Place, end: Int, length: Int, number: PageNumber?, hasPages: Boolean): PagesLeft? {
    if (hasPages) return PagesLeft((end - place.offset - 1).coerceAtLeast(0), exact = true)
    val page = place.page ?: return null
    if (number == null || number.of < 1) return null
    val perPage = length.toDouble() / number.of
    // Right after a jump the page is still the old one.
    val after = if (place.offset in page.start until page.end) page.end.toDouble() else place.offset + perPage
    // A few characters more are no page of their own: the guess is not that good.
    return PagesLeft(ceil((end - after) / perPage - 0.1).toInt().coerceAtLeast(if (after < end) 1 else 0), exact = after >= end)
}

/** The time that was read on this [day], as the statistics count it. */
fun readOn(day: LocalDate, times: List<ReadTime>): Long = times.filter { Instant.ofEpochMilli(it.startedAt).atZone(ZoneId.of(it.zone)).toLocalDate() == day }.sumOf { it.readMs }
