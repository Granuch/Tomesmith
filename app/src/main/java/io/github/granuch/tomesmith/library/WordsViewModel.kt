package io.github.granuch.tomesmith.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.granuch.tomesmith.book.folded
import io.github.granuch.tomesmith.data.LibraryBook
import io.github.granuch.tomesmith.data.LibraryDao
import io.github.granuch.tomesmith.data.NotesDao
import io.github.granuch.tomesmith.data.WordEntity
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

class WordsViewModel(library: LibraryDao, notes: NotesDao) : ViewModel() {
    /** The newest one first. Null until the data has arrived. */
    val state: StateFlow<List<BookWord>?> = combine(notes.words(), library.booksWithWords(), library.books()) { words, books, here ->
        val known = books.associateBy { it.id }
        val ids = here.mapTo(HashSet()) { it.id }
        words.mapNotNull { word -> known[word.bookId]?.let { BookWord(word, it, it.id in ids) } }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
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
