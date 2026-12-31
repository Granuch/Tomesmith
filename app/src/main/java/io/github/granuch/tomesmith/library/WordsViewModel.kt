package io.github.granuch.tomesmith.library

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.granuch.tomesmith.book.folded
import io.github.granuch.tomesmith.data.LibraryBook
import io.github.granuch.tomesmith.data.LibraryDao
import io.github.granuch.tomesmith.data.NotesDao
import io.github.granuch.tomesmith.data.WordEntity
import io.github.granuch.tomesmith.data.WordReviewEntity
import io.github.granuch.tomesmith.settings.RepetitionSettings
import io.github.granuch.tomesmith.settings.SettingsStore
import io.github.granuch.tomesmith.translation.Translated
import io.github.granuch.tomesmith.translation.TranslationException
import io.github.granuch.tomesmith.translation.Translator
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** A word that was looked up. [here] is false when the file of its book is gone and it cannot be opened. */
data class BookWord(val word: WordEntity, val book: LibraryBook, val here: Boolean)

/** The words that have every word of [query] in themselves, the sentence, the meaning, or the title and the authors of the book. */
fun List<BookWord>.only(query: String): List<BookWord> {
    val wanted = folded(query).split(' ').filter { it.isNotEmpty() }
    if (wanted.isEmpty()) return this
    return filter { item ->
        val text = folded(listOfNotNull(item.word.word, item.word.sentence, item.word.meaning, item.book.title, item.book.authors).joinToString(" "))
        wanted.all { it in text }
    }
}

/** All words with their books, the newest one first. */
fun bookWords(library: LibraryDao, notes: NotesDao): Flow<List<BookWord>> = combine(notes.words(), library.booksWithWords(), library.books()) { words, books, here ->
    val known = books.associateBy { it.id }
    val ids = here.mapTo(HashSet()) { it.id }
    words.mapNotNull { word -> known[word.bookId]?.let { BookWord(word, it, it.id in ids) } }
}

/** The words, how the repetition of each of them went until now, by the number of the word, and how the user repeats. */
data class WordsState(val words: List<BookWord>, val reviews: Map<Long, WordReviewEntity>, val repetition: RepetitionSettings)

class WordsViewModel(library: LibraryDao, notes: NotesDao, private val translator: Translator, private val settings: SettingsStore) : ViewModel() {
    /** Null until the data has arrived. */
    val state: StateFlow<WordsState?> = combine(bookWords(library, notes), notes.reviews(), settings.repetition) { words, reviews, repetition -> WordsState(words, reviews.associateBy { it.wordId }, repetition) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun setNewPerDay(count: Int?) {
        viewModelScope.launch { settings.updateRepetition { it.copy(newPerDay = count) } }
    }

    fun setMixed(mixed: Boolean) {
        viewModelScope.launch { settings.updateRepetition { it.copy(mixed = mixed) } }
    }

    /**
     * [words] as a file for Anki, with their sentences translated where there is a model. A sentence that cannot be
     * translated is left out, and the card is made without it.
     */
    suspend fun forAnki(words: List<BookWord>): String {
        val translations = HashMap<Long, Translated>()
        for (item in words) {
            val word = item.word
            try {
                translator.translate(item.book.language, word.sentence, word.foundAt, word.foundAt + word.foundLength)?.let { translations[word.id] = it }
            } catch (e: TranslationException) {
                Log.w("WordsViewModel", "A sentence was not translated for Anki", e)
            }
        }
        return wordsForAnki(words, translations)
    }
}

/** The page of one word. */
class WordViewModel(private val id: Long, library: LibraryDao, private val notes: NotesDao) : ViewModel() {
    val state: StateFlow<BookWord?> = combine(notes.word(id), library.booksWithWords(), library.books().map { books -> books.mapTo(HashSet()) { it.id } }) { word, books, here ->
        books.find { it.id == word?.bookId }?.let { BookWord(word!!, it, it.id in here) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun save(word: String, meaning: String, onSaved: () -> Unit) {
        viewModelScope.launch {
            notes.correctWord(id, word.trim(), meaning.trim().ifEmpty { null })
            onSaved()
        }
    }

    fun remove(onRemoved: () -> Unit) {
        viewModelScope.launch {
            notes.removeWord(id)
            onRemoved()
        }
    }
}
