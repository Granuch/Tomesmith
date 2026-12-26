package io.github.granuch.tomesmith.stats

import io.github.granuch.tomesmith.data.LibraryBook
import java.time.LocalDate
import java.time.Month

/** A finished book on the shelf of a year. [readMs] is the time it took, as far as Tomesmith knows, and [rating] the user's own. */
data class YearBook(val book: LibraryBook, val date: LocalDate, val yearOnly: Boolean, val readMs: Long, val rating: Int?)

/** What there is to say about a [year]. Whatever is null or empty is not known, and nothing is said about it. */
class YearInBooks(
    val year: Int,
    /** In the order in which they were finished. Those without a day come last. */
    val books: List<YearBook>,
    val readMs: Long,
    val readingDays: Int,
    /** The book that took the most time in this year, also when it is not finished. */
    val most: BookTime?,
    val longest: Session?,
    val month: Month?,
    val monthMs: Long,
    /** The hour of the day with the most reading. */
    val hour: Int?,
    /** All books with the highest rating of the year. */
    val best: List<YearBook>,
    val quotes: Int,
    /** The day when the counting of time began, if that was in the middle of the year. */
    val since: LocalDate?,
)

/** [ratings] belong to the ids of books, and [quoteDays] are the days when quotes were made. */
fun History.inBooks(year: Int, ratings: Map<Long, Int>, quoteDays: List<LocalDate>): YearInBooks {
    val inside = moments.filter { it.date.year == year }
    val byMonth = inside.groupBy { it.date.month }.mapValues { (_, all) -> all.sumOf(Moment::readMs) }
    val hours = LongArray(24).also { hours -> inside.forEach { hours[it.quarter / 4] += it.readMs } }
    val books = finished.filter { it.date.year == year }.map { YearBook(it.book, it.date, it.yearOnly, timeUntil(it), ratings[it.book.id]) }
    val highest = books.mapNotNull { it.rating }.maxOrNull()
    val month = byMonth.maxByOrNull { it.value }
    val first = moments.minOfOrNull { it.date }
    return YearInBooks(
        year = year,
        books = books,
        readMs = inside.sumOf { it.readMs },
        readingDays = inside.distinctBy { it.date }.size,
        most = books(inside).firstOrNull(),
        longest = sessions.filter { it.start.year == year }.maxByOrNull { it.readMs },
        month = month?.key,
        monthMs = month?.value ?: 0,
        hour = if (inside.isEmpty()) null else hours.indices.maxBy { hours[it] },
        best = if (highest == null) emptyList() else books.filter { it.rating == highest }.distinctBy { it.book.id },
        quotes = quoteDays.count { it.year == year },
        // Somebody who begins on the first days has the whole year.
        since = first?.takeIf { it.year == year && it.dayOfYear > 7 },
    )
}

/** The time for a book up to the day when it was finished. When it was read again, only since the time before. */
private fun History.timeUntil(finish: FinishedBook): Long {
    val before = finished.takeWhile { it !== finish }.lastOrNull { it.book.id == finish.book.id }?.lastDay
    return moments.filter { it.bookId == finish.book.id && it.date <= finish.lastDay && (before == null || it.date > before) }.sumOf { it.readMs }
}

/** With a year only, any day of it may have been the last one. */
private val FinishedBook.lastDay: LocalDate get() = if (yearOnly) LocalDate.of(date.year, 12, 31) else date
