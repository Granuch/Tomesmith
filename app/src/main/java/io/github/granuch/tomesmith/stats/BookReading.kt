package io.github.granuch.tomesmith.stats

import io.github.granuch.tomesmith.data.LibraryDao
import io.github.granuch.tomesmith.data.ReadPage
import io.github.granuch.tomesmith.data.ReadingDao
import io.github.granuch.tomesmith.library.allVersions
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map

/** How long a book was read and on how many [days]. When a part of it was read somewhere else, [whole] is false and the time says less than it seems. */
data class BookReading(val readMs: Long, val days: Int, val whole: Boolean)

/** Everything that was read in a book, in all its versions, and when it was finished. */
class BookPages(val pages: List<ReadPage>, val finishes: List<Long>)

@OptIn(ExperimentalCoroutinesApi::class)
fun pagesOf(bookId: Long, reading: ReadingDao, library: LibraryDao): Flow<BookPages> = library.allVersionFacts().map { allVersions(bookId, it) }.distinctUntilChanged()
    .flatMapLatest { ids -> combine(reading.readPages(ids), reading.finishTimes(ids), ::BookPages) }

private const val MINUTE_MS = 60_000L

/** Pages that were only leafed over do not count, and somebody may leave out a preface. */
private const val NEARLY_ALL = 0.9

/**
 * How much of the text up to the place [until] these pages cover. The same page counts once. A newer version of a book
 * is mostly a little longer than the one before, so a place is about the same in both, and what was added is at the end.
 */
internal fun covered(pages: List<ReadPage>, until: Int = Int.MAX_VALUE): Int {
    var covered = 0
    var reached = 0
    for (page in pages.sortedBy { it.start }) {
        val end = page.end.coerceAtMost(until)
        if (end > reached) {
            covered += end - maxOf(reached, page.start)
            reached = end
        }
    }
    return covered
}

/** What is known about the reading of a book up to the place [until], or null when nobody knows the place. Null when it is less than a minute. */
fun readingOf(pages: List<ReadPage>, until: Int?): BookReading? {
    val readMs = pages.sumOf { it.readMs }
    if (readMs < MINUTE_MS) return null
    // Somebody who only looks for a place has not read on that day.
    val days = pages.groupBy { Instant.ofEpochMilli(it.openedAt).atZone(ZoneId.of(it.zone)).toLocalDate() }.count { (_, day) -> day.sumOf { it.readMs } >= MINUTE_MS }
    return BookReading(readMs, days.coerceAtLeast(1), until != null && covered(pages, until) >= NEARLY_ALL * until)
}

/**
 * The pages since a book of this [length] was begun for the last time. To read it again takes at least half of the
 * book, as in [ReadingDao.finish], and half of what was read before: chapters that a newer version has added are new.
 */
fun lastReading(book: BookPages, length: Int): List<ReadPage> {
    for (finish in book.finishes.sortedDescending()) {
        val (since, before) = book.pages.partition { it.openedAt > finish }
        val again = covered(since) + covered(before) - covered(book.pages)
        if (covered(since) >= length / 2 && again >= covered(before) / 2) return since
    }
    return book.pages
}
