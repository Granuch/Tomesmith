package io.github.granuch.tomesmith.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.granuch.tomesmith.book.BookFormat
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReadingDaoTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val directory = File(context.cacheDir, "reading-test-${System.nanoTime()}").apply { mkdirs() }
    private val database = run {
        val file = File(directory, "library.db")
        OldDatabase.create(file, version = 1)
        AppDatabase.open(context, file.path)
    }
    private val reading = database.reading()

    @After fun close() {
        database.close()
        directory.deleteRecursively()
    }

    @Test fun aDeletedSessionTakesItsPagesAndLeavesThePlace() = runBlocking {
        reading.deleteSession(1)
        assertEquals(listOf(2L), reading.sessionTimes().first().map { it.id })
        assertEquals(30_000L, reading.summary().readMs)
        assertEquals(120, reading.position(7)?.charOffset)
    }

    @Test fun thePaceKnowsTheWholeTimeOfAPage() = runBlocking {
        fun visit(shown: Long, counted: Long, length: Int) = PageVisitEntity(sessionId = 2, openedAt = 5, shownMs = shown, countedMs = counted, startOffset = 0, endOffset = length)
        reading.addVisit(visit(shown = 200_000, counted = 120_000, length = 100))
        // The phone was forgotten, and a page was leafed through.
        reading.addVisit(visit(shown = 900_000, counted = 120_000, length = 1000))
        reading.addVisit(visit(shown = 800, counted = 0, length = 1000))
        assertEquals(BookPace(8, BookFormat.EPUB, 160, 230_000), reading.paces().first().single { it.bookId == 8L })
        // The same for every quarter of an hour, but the counted time has the forgotten page as well.
        assertEquals(ReadTime(8, "UTC", 0, readMs = 270_000, length = 160, paceMs = 230_000), reading.readTimes().first().single { it.bookId == 8L })
    }

    @Test fun whatWasReadInSeveralVersionsComesTogether() = runBlocking {
        reading.deleteSession(2)
        val session = reading.startSession(ReadingSessionEntity(bookId = 8, startedAt = 5, zone = "UTC"))
        fun visit(at: Long, counted: Long, from: Int, to: Int) = PageVisitEntity(sessionId = session, openedAt = at, shownMs = 9_000, countedMs = counted, startOffset = from, endOffset = to)
        reading.addVisit(visit(20, 9_000, from = 50, to = 100))
        reading.addVisit(visit(10, 7_000, from = 0, to = 50))
        reading.addVisit(visit(30, 0, from = 100, to = 200))
        assertEquals(listOf(ReadPage(10, "UTC", 7_000, 0, 50), ReadPage(20, "UTC", 9_000, 50, 100)), reading.readPages(listOf(8)).first())
        assertEquals("Several versions together", 60_000L + 16_000, reading.readPages(listOf(7, 8)).first().sumOf { it.readMs })
        assertEquals(emptyList<ReadPage>(), reading.readPages(emptyList()).first())
        reading.saveFinish(BookFinishEntity(bookId = 8, finishedAt = 40, zone = "UTC"))
        assertEquals(listOf(40L), reading.finishTimes(listOf(7, 8)).first().filter { it == 40L })
        assertEquals("Also books without a file", setOf(7L, 8L), database.library().allVersionFacts().first().map { it.id }.toSet().intersect(setOf(7L, 8L)))
    }

    @Test fun leafingBackIsNotReadingAgain() = runBlocking {
        suspend fun read(at: Long, from: Int, to: Int, counted: Long = 5_000) = reading.addVisit(PageVisitEntity(sessionId = 1, openedAt = at, shownMs = counted, countedMs = counted, startOffset = from, endOffset = to))
        suspend fun days() = reading.finishesOf(7).first().map { it.finishedAt }
        reading.finish(7, 10_000, "UTC", length = 500)
        assertEquals("The first time counts, however little was read here", listOf(10_000L), days())
        assertEquals(BookStatus.FINISHED, database.library().book(7)?.status)
        read(11_000, 0, 200)
        read(12_000, 200, 499, counted = 0)
        reading.finish(7, 13_000, "UTC", length = 500)
        assertEquals("Two fifths were read and the rest leafed through", listOf(10_000L), days())
        read(14_000, 200, 250)
        reading.finish(7, 15_000, "UTC", length = 500)
        assertEquals(listOf(10_000L, 15_000L), days())
        read(16_000, 0, 200)
        reading.finish(7, 17_000, "UTC", length = 500)
        assertEquals("What was read before the last time does not count again", listOf(10_000L, 15_000L), days())
    }

    @Test fun aYearWithoutADayIsNoLastTime() = runBlocking {
        suspend fun finishes() = reading.finishesOf(7).first().map { it.finishedAt to it.yearOnly }
        val year = BookFinishEntity.inYear(2026, bookId = 7)
        reading.saveFinish(year)
        reading.finish(7, 5_000, "UTC", length = 500)
        assertEquals("60 of 500 were read here, so the end was only looked at", listOf(year.finishedAt to true), finishes())
        // Long before the day that stands for the year.
        reading.addVisit(PageVisitEntity(sessionId = 1, openedAt = 6_000, shownMs = 5_000, countedMs = 5_000, startOffset = 60, endOffset = 400))
        reading.finish(7, 7_000, "UTC", length = 500)
        assertEquals(listOf(7_000L to false, year.finishedAt to true), finishes())
        reading.finish(7, 8_000, "UTC", length = 500)
        assertEquals("Now there is a last time", 2, finishes().size)
    }

    @Test fun finishedBooksWithoutADayAreAskedForUntilThereIsAnAnswer() = runBlocking {
        suspend fun undated() = database.library().undatedBooks().first().map { it.id }
        assertEquals("One is being read, the other has no file", emptyList<Long>(), undated())
        reading.setStatus(7, BookStatus.FINISHED)
        assertEquals(listOf(7L), undated())
        reading.answer(7, null, BookFinishEntity.inYear(2020, 7), leftOut = false)
        val first = reading.finishesOf(7).first().single()
        reading.answer(7, first, BookFinishEntity.on(LocalDate.of(2021, 3, 4), 7), leftOut = false)
        assertEquals("Another answer replaces the first one", listOf(Triple(first.id, LocalDate.of(2021, 3, 4), false)), reading.finishesOf(7).first().map { Triple(it.id, it.day, it.yearOnly) })
        assertEquals(emptyList<Long>(), undated())
        reading.answer(7, reading.finishesOf(7).first().single(), null, leftOut = true)
        assertEquals(Triple(0, listOf(7L), emptyList<Long>()), Triple(reading.finishesOf(7).first().size, reading.leftOut().first(), undated()))
        database.library().inherit(from = 7, to = 8)
        assertEquals("A new version of the book is left out too", listOf(7L, 8L), reading.leftOut().first().sorted())
        reading.answer(7, null, null, leftOut = false)
        assertEquals(listOf(7L), undated())
    }

    @Test fun aNewVersionOfABookTakesTheDaysOver() = runBlocking {
        reading.finish(8, 10_000, "UTC", length = 60)
        database.library().inherit(from = 8, to = 7)
        assertEquals(listOf(7L), reading.finishes().first().map { it.bookId })
    }

    @Test fun sessionsHaveTheirTimeAndEmptyOnesAreLeftOut() = runBlocking {
        // A page that was only leafed through does not count.
        val leafed = reading.startSession(ReadingSessionEntity(bookId = 7, startedAt = 3000, zone = "UTC"))
        reading.addVisit(PageVisitEntity(sessionId = leafed, openedAt = 3000, shownMs = 900, countedMs = 0, startOffset = 0, endOffset = 50))
        reading.addVisit(PageVisitEntity(sessionId = 1, openedAt = 90_000, shownMs = 5_000, countedMs = 5_000, startOffset = 60, endOffset = 120))
        reading.startSession(ReadingSessionEntity(bookId = 7, startedAt = 4000, zone = "UTC"))
        assertEquals(
            setOf(SessionTime(1, 7, "Europe/Kyiv", 1000, 65_000), SessionTime(2, 8, "UTC", 2000, 30_000)),
            reading.sessionTimes().first().toSet(),
        )
    }
}
