package io.github.granuch.tomesmith.library

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.granuch.tomesmith.book.Author
import io.github.granuch.tomesmith.book.BookFormat
import io.github.granuch.tomesmith.book.BookMetadata
import io.github.granuch.tomesmith.data.AppDatabase
import io.github.granuch.tomesmith.data.BookEntity
import io.github.granuch.tomesmith.data.BookFileEntity
import io.github.granuch.tomesmith.data.WordEntity
import io.github.granuch.tomesmith.data.WordReviewEntity
import io.github.granuch.tomesmith.translation.TranslationCatalog
import io.github.granuch.tomesmith.translation.TranslationStore
import io.github.granuch.tomesmith.translation.Translator
import java.io.File
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

/** With the real database, and without a translation model. */
@RunWith(AndroidJUnit4::class)
class RepetitionViewModelTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val directory = File(context.cacheDir, "repetition-test-${System.nanoTime()}").apply { mkdirs() }
    private val database = AppDatabase.open(context, File(directory, "library.db").path)
    private val library = database.library()
    private val notes = database.notes()
    private val scope = CoroutineScope(Dispatchers.Default + Job())
    private val catalog = TranslationCatalog.parse(context.assets.open("translator/catalog.json").use { it.readBytes().decodeToString() })
    private val translator = Translator(context, TranslationStore(scope, File(directory, "translation"), catalog))
    private val zone = ZoneId.of("Europe/Kyiv")
    private var now = LocalDateTime.parse("2026-12-31T20:00").atZone(zone).toInstant().toEpochMilli()

    @After fun close() {
        scope.cancel()
        database.close()
        directory.deleteRecursively()
    }

    private suspend fun book(title: String): Long = library.saveBook(
        BookEntity(contentHash = title, format = BookFormat.FB2, title = title, language = "en", annotation = null, seriesId = null, seriesNumber = null, coverFile = null, addedAt = 0, metadataVersion = 1),
        BookMetadata(title, listOf(Author("Ann", "Ann")), null, emptyList(), null, null, null),
        BookFileEntity(title, null, title, "", 1, 1, null),
    )

    private suspend fun word(book: Long, word: String, createdAt: Long): Long =
        notes.add(WordEntity(0, book, word, "meaning of $word", "A $word here.", 2, word.length, 0, 0, null, null, createdAt))

    private fun main(action: () -> Unit) = InstrumentationRegistry.getInstrumentation().runOnMainSync(action)

    private fun model(query: String = "", set: RepeatSet = RepeatSet.TODAY, mixed: Boolean = false, perDay: Int? = null) = RepetitionViewModel(query, set, mixed, perDay, library, notes, translator, scope, { now }, zone)

    private suspend fun RepetitionViewModel.settled(): RepetitionState = withTimeout(10_000) { state.first { it.ready && it.translation != CardTranslation.Waiting || it.ready && it.card == null } }

    private suspend fun reviews() = notes.reviews().first().associateBy { it.wordId }

    /** Waits until the database holds [expected], because answers are written after the next card is there. */
    private suspend fun stored(expected: Set<WordReviewEntity>) = assertEquals(expected, withTimeoutOrNull(5_000) { notes.reviews().first { it.toSet() == expected } }?.toSet() ?: reviews().values.toSet())

    @Test fun answersAreTakenBackOneAfterTheOther() = runBlocking {
        val island = book("Treasure Island")
        val (chest, parrot, whale) = Triple(word(island, "chest", 1), word(island, "parrot", 2), word(island, "whale", 3))
        val known = WordReviewEntity(whale, now - 86_400_000, 4, 2500, 2, 0, now - 5 * 86_400_000L)
        notes.setReview(known)
        val model = model()
        assertEquals(whale to false, model.settled().let { it.card!!.word.id to it.undoable })
        main { model.answer(Recall.FORGOT) }
        main { model.answer(Recall.KNOW) }
        main { model.answer(Recall.HARD) }
        assertEquals("The forgotten one is at the end", whale to 1, model.settled().let { it.card!!.word.id to it.left })
        main { model.answer(Recall.KNOW) }
        assertEquals(null to true, model.settled().let { it.card to it.undoable })
        assertEquals(setOf(chest, parrot, whale), withTimeout(5_000) { notes.reviews().first { all -> all.size == 3 && all.none { it.reps == 0 } } }.mapTo(HashSet()) { it.wordId })

        // From the end back to the beginning.
        main { model.undo() }
        assertEquals(listOf(whale, true, 3, 1), model.settled().let { listOf(it.card!!.word.id, it.shown, it.answered, it.left) })
        main { model.undo() }
        assertEquals(listOf(parrot, true, 2, 2), model.settled().let { listOf(it.card!!.word.id, it.shown, it.answered, it.left) })
        main { model.undo() }
        main { model.undo() }
        assertEquals(listOf(whale, true, 0, 3, false), model.settled().let { listOf(it.card!!.word.id, it.shown, it.answered, it.left, it.undoable) })
        stored(setOf(known))

        // As if nothing had happened: the same words come in the same order, the forgotten one only once.
        main { model.answer(Recall.KNOW) }
        assertEquals(chest to 2, model.settled().let { it.card!!.word.id to it.left })
        main { model.answer(Recall.KNOW) }
        main { model.answer(Recall.KNOW) }
        assertNull(model.settled().card)
        assertEquals(10, withTimeout(5_000) { notes.reviews().first { it.size == 3 } }.single { it.wordId == whale }.intervalDays)
    }

    /** Many quick taps: what was answered last has to be in the database. */
    @Test fun quickAnswersAreWrittenInTheirOrder() = runBlocking {
        val island = book("Treasure Island")
        val ids = (1L..20).map { word(island, "word$it", it) }
        val model = model()
        model.settled()
        main { for (i in ids) { model.answer(Recall.FORGOT); model.undo(); model.answer(Recall.HARD); model.undo(); model.answer(Recall.KNOW) } }
        val expected = ids.mapTo(HashSet()) { nextReview(it, null, Recall.KNOW, now, zone) }
        stored(expected)
        Thread.sleep(500)
        assertEquals("Nothing comes late", expected, reviews().values.toSet())
    }

    @Test fun theSetAndTheNumberOfNewWordsAreKept() = runBlocking {
        val island = book("Treasure Island")
        val ids = (1L..12).map { word(island, "word$it", it) }
        val later = WordReviewEntity(ids[0], now + 5 * 86_400_000L, 10, 2500, 3, 1, now)
        notes.setReview(later)
        assertEquals(3, model(perDay = 3).settled().left)
        assertEquals(11, model(set = RepeatSet.NEW, perDay = 3).settled().left)
        assertEquals(ids[0], model(set = RepeatSet.FORGOTTEN).settled().card!!.word.id)
        assertEquals(12, model(set = RepeatSet.ALL, mixed = true).settled().left)
        val early = model(set = RepeatSet.FORGOTTEN)
        early.settled()
        main { early.answer(Recall.KNOW) }
        assertNull(early.settled().card)
        main { early.undo() }
        assertEquals("Also an answer that changed nothing is taken back", ids[0] to 0, early.settled().let { it.card!!.word.id to it.answered })
        stored(setOf(later))
        main { early.answer(Recall.FORGOT) }
        assertEquals("Forgotten before its day: once more", ids[0], early.settled().card!!.word.id)
        assertEquals(2, withTimeout(5_000) { notes.reviews().first { it.single().lapses == 2 } }.single().lapses)
    }

    @Test fun theWordsOfTodayComeOneAfterTheOther() = runBlocking {
        val island = book("Treasure Island")
        val moby = book("Moby-Dick")
        val (parrot, chest) = word(island, "parrot", 2) to word(island, "chest", 1)
        val whale = word(moby, "whale", 3)
        // A word that came before, and comes today again, goes before the new ones.
        notes.setReview(WordReviewEntity(whale, now - 86_400_000, 1, 2500, 1, 0, now - 2 * 86_400_000))
        val model = model()
        var state = model.settled()
        assertEquals(listOf(whale, 3), listOf(state.card!!.word.id, state.left.toLong()))
        assertEquals("Without a model the sentence stays as it is", CardTranslation.None, state.translation)
        assertEquals(false, state.shown)
        main { model.show() }
        assertEquals(true, model.state.value.shown)
        main { model.answer(Recall.KNOW) }
        state = model.settled()
        assertEquals("The new ones in the order in which they were kept", chest, state.card!!.word.id)
        main { model.answer(Recall.FORGOT) }
        assertEquals(parrot, model.settled().card!!.word.id)
        main { model.answer(Recall.KNOW) }
        state = model.settled()
        assertEquals("The forgotten one comes once more", chest, state.card!!.word.id)
        assertEquals(1, state.left)
        main { model.answer(Recall.HARD) }
        state = model.settled()
        assertNull(state.card)
        assertEquals(4, state.answered)
        val saved = withTimeout(10_000) { notes.reviews().first { reviews -> reviews.size == 3 && reviews.single { it.wordId == chest }.reps == 1 } }.associateBy { it.wordId }
        assertEquals(4, saved.getValue(whale).intervalDays)
        assertEquals(1, saved.getValue(parrot).intervalDays)
        assertEquals(1, saved.getValue(chest).intervalDays)
        assertEquals("Nothing more today", null, model().settled().card)
        now += 86_400_000
        assertEquals("Tomorrow two of them come again", 2, model().settled().left)
        assertEquals("Only those that the search finds", listOf(parrot), model("treasure parrot").settled().card?.word?.id?.let(::listOf))
        assertEquals(3, reviews().size)
    }
}
