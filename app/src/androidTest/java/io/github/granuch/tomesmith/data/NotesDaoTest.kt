package io.github.granuch.tomesmith.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NotesDaoTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val directory = File(context.cacheDir, "notes-test-${System.nanoTime()}").apply { mkdirs() }

    // Has the books 7 and 8.
    private val database = File(directory, "library.db").let { file ->
        OldDatabase.create(file, version = 5)
        AppDatabase.open(context, file.path)
    }
    private val notes = database.notes()

    @After fun close() {
        database.close()
        directory.deleteRecursively()
    }

    private fun bookmark(offset: Int, book: Long = 7) = BookmarkEntity(bookId = book, charOffset = offset, excerpt = "at $offset", createdAt = 1)

    private suspend fun places(book: Long = 7) = notes.bookmarks(book).first().map { it.charOffset }

    @Test fun aSecondTapTakesTheBookmarkAway() = runBlocking {
        notes.toggle(bookmark(200), end = 300)
        notes.toggle(bookmark(100), end = 200)
        notes.toggle(bookmark(100, book = 8), end = 200)
        assertEquals(listOf(100, 200), places())
        notes.toggle(bookmark(100), end = 200)
        assertEquals("The next page and the other book keep theirs", listOf(200) to listOf(100), places() to places(8))
    }

    @Test fun withAnotherFontThePageStillHasItsBookmark() = runBlocking {
        notes.toggle(bookmark(100), end = 200)
        notes.toggle(bookmark(200), end = 300)
        // One large page now holds both.
        notes.toggle(bookmark(50), end = 250)
        assertEquals(emptyList<Int>(), places())
        notes.toggle(bookmark(50), end = 250)
        assertEquals(listOf(50), places())
    }

    private fun quote(note: String?, end: Int = 20) = QuoteEntity(bookId = 7, startOffset = 10, endOffset = end, text = "words", note = note, createdAt = 1)

    @Test fun theSameWordsMakeOneQuoteAndNoNoteIsReplaced() = runBlocking {
        suspend fun all() = notes.quotes(7).first().map { it.endOffset to it.note }
        notes.save(quote(null))
        notes.save(quote(null))
        notes.save(quote(null, end = 30))
        assertEquals(listOf(20 to null, 30 to null), all())
        notes.save(quote("First"))
        assertEquals(listOf(20 to "First", 30 to null), all())
        notes.save(quote("Second"))
        notes.save(quote(null))
        assertEquals(listOf(20 to "First", 20 to "Second", 30 to null), all().sortedBy { "${it.first}${it.second}" })
        val id = notes.quotes(7).first().first { it.note == "First" }.id
        notes.setNote(id, null)
        notes.removeQuote(id)
        assertEquals(listOf(20 to "Second", 30 to null), all())
    }

    @Test fun theLastColorCountsAndTouchesNothingElse() = runBlocking {
        suspend fun all() = notes.quotes(7).first().map { Triple(it.endOffset, it.color, it.note) }
        notes.save(quote("Mine"))
        notes.save(quote(null, end = 30))
        assertEquals(listOf(Triple(20, QuoteColor.BLUE, "Mine"), Triple(30, QuoteColor.BLUE, null)), all())
        notes.save(quote(null).copy(color = QuoteColor.GREEN))
        assertEquals("The same words once more", listOf(Triple(20, QuoteColor.GREEN, "Mine"), Triple(30, QuoteColor.BLUE, null)), all())
        notes.setColor(notes.quotes(7).first().last().id, QuoteColor.RED)
        notes.save(quote("Later", end = 30))
        assertEquals("A note does not change the color", listOf(Triple(20, QuoteColor.GREEN, "Mine"), Triple(30, QuoteColor.RED, "Later")), all())
    }

    @Test fun aRatingAndAReviewNeverEraseEachOther() = runBlocking {
        suspend fun saved() = notes.review(7).first()?.let { it.rating to it.review }
        notes.rate(7, 8, 1)
        notes.review(7, "  Slow, but good.\n", 2)
        assertEquals(8 to "Slow, but good.", saved())
        notes.rate(7, 10, 3)
        assertEquals(BookReviewEntity(7, 10, "Slow, but good.", 3), notes.review(7).first())
        notes.rate(7, null, 4)
        assertEquals("Only the rating is gone", null to "Slow, but good.", saved())
        notes.rate(7, 1, 5)
        notes.review(7, " ", 6)
        assertEquals("Only the review is gone", 1 to null, saved())
        assertEquals("The other book has none", null, notes.review(8).first())
        notes.rate(7, null, 7)
        assertEquals("Nothing is left to keep", null, notes.review(7).first())
    }

    private fun word(word: String, sentence: String, book: Long = 7, at: Long = 1) = WordEntity(bookId = book, word = word, meaning = null, sentence = sentence, foundAt = sentence.indexOf(word), foundLength = word.length, startOffset = 10, endOffset = 16, startLetter = null, endLetter = null, createdAt = at)

    @Test fun aWordIsKeptOnceInEveryBook() = runBlocking {
        suspend fun all() = notes.words().first().map { Triple(it.bookId, it.word, it.sentence) }
        notes.keep(word("бричку", "Он видел бричку."))
        notes.keep(word("Бричку", "Бричку продали.", at = 2))
        notes.keep(word("бричку", "Другая книга, и бричку тоже.", book = 8, at = 3))
        assertEquals("The newest first, and the first sentence stays", listOf(Triple(8L, "бричку", "Другая книга, и бричку тоже."), Triple(7L, "бричку", "Он видел бричку.")), all())
        val id = notes.wordsOf(7).single().id
        notes.correctWord(id, "бричка", "лёгкая повозка")
        notes.keep(word("бричку", "Снова бричку.", at = 4))
        notes.keep(word("бричка", "Снова бричка.", at = 5))
        val kept = notes.wordsOf(7).single()
        assertEquals("A corrected word is known in both forms", listOf("бричка", "лёгкая повозка", "Он видел бричку.", "бричку"), listOf(kept.word, kept.meaning, kept.sentence, kept.found))
        notes.removeWord(id)
        assertEquals(null, notes.word(id).first())
        notes.keep(word("бричку", "Снова бричку.", at = 6))
        assertEquals("After it was deleted it can come again", 1, notes.wordsOf(7).size)
    }

    @Test fun aMissingMeaningIsFilledInAndAWrittenOneStays() = runBlocking {
        val id = notes.keep(word("бричку", "Он видел бричку."))
        assertEquals("A new word has a number", notes.wordsOf(7).single().id, id)
        assertEquals("An old one has none", null, notes.keep(word("бричка", "Снова бричку.").copy(foundAt = 6, foundLength = 6, meaning = "carriage")))
        assertEquals("carriage", notes.wordsOf(7).single().meaning)
        notes.correctWord(id!!, "бричка", "моё значение")
        notes.keep(word("бричку", "Снова бричку.").copy(meaning = "carriage"))
        assertEquals("моё значение", notes.wordsOf(7).single().meaning)
    }

    @Test fun onlyRatingsThatExistAreSaved() = runBlocking {
        notes.rate(7, 5, 1)
        for (wrong in listOf(0, 11, -1)) assertThrows(IllegalArgumentException::class.java) { runBlocking { notes.rate(7, wrong, 2) } }
        assertEquals(BookReviewEntity(7, 5, null, 1), notes.review(7).first())
    }

    @Test fun quotesOnOnePageAreToldApartByTheirLetters() = runBlocking {
        fun onPage(start: Int, note: String? = null) = QuoteEntity(bookId = 7, startOffset = 3, endOffset = 4, text = "words", note = note, createdAt = 1, startLetter = start, endLetter = start + 5)
        for (start in listOf(90, 10, 40, 10)) notes.save(onPage(start))
        notes.save(onPage(40, "Mine"))
        assertEquals("In the order of the page", listOf(10 to null, 40 to "Mine", 90 to null), notes.quotes(7).first().map { it.startLetter to it.note })
        assertEquals(listOf(10, 40, 90), notes.allQuotes().first().map { it.startLetter })
    }
}
