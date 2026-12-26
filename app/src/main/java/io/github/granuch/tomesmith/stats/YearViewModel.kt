package io.github.granuch.tomesmith.stats

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.granuch.tomesmith.data.BookFinishEntity
import io.github.granuch.tomesmith.data.LibraryBook
import io.github.granuch.tomesmith.data.LibraryDao
import io.github.granuch.tomesmith.data.NotesDao
import io.github.granuch.tomesmith.data.ReadingDao
import io.github.granuch.tomesmith.book.folded
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** The page about one year. */
class YearViewModel(year: Int, reading: ReadingDao, library: LibraryDao, notes: NotesDao) : ViewModel() {
    /** Null until the data has arrived from the disk. */
    val state: StateFlow<YearInBooks?> = combine(historyOf(reading, library), notes.ratings(), notes.quoteTimes()) { history, reviews, quotes ->
        val zone = ZoneId.systemDefault()
        history.inBooks(year, reviews.mapNotNull { review -> review.rating?.let { review.bookId to it } }.toMap(), quotes.map { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() })
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}

/** A finished book of which nobody knew when, and what the user has answered since. */
data class UndatedBook(val book: LibraryBook, val finish: BookFinishEntity?, val leftOut: Boolean)

/** Asks for the years of finished books. A book stays in the list after an answer, so that a slip can be corrected. */
class UndatedViewModel(private val reading: ReadingDao, library: LibraryDao, private val saved: SavedStateHandle) : ViewModel() {
    val state: StateFlow<List<UndatedBook>?> = combine(saved.getStateFlow<LongArray?>(BOOKS, null).filterNotNull(), library.books(), reading.finishes(), reading.leftOut()) { ids, books, finishes, leftOut ->
        books.filter { it.id in ids }.sortedBy { folded(it.title) }.map { book -> UndatedBook(book, finishes.lastOrNull { it.bookId == book.id }, book.id in leftOut) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    init {
        if (saved.get<LongArray>(BOOKS) == null) viewModelScope.launch { saved[BOOKS] = library.undatedBooks().first().map { it.id }.toLongArray() }
    }

    /** The same year once more takes the answer back. */
    fun setYear(book: UndatedBook, year: Int) {
        val same = book.finish?.let { it.yearOnly && it.day.year == year } == true
        answer(book, if (same) null else BookFinishEntity.inYear(year, book.book.id))
    }

    fun setDay(book: UndatedBook, day: LocalDate) = answer(book, BookFinishEntity.on(day, book.book.id))

    fun leaveOut(book: UndatedBook, on: Boolean) = answer(book, null, on)

    private fun answer(book: UndatedBook, finish: BookFinishEntity?, leftOut: Boolean = false) {
        viewModelScope.launch { reading.answer(book.book.id, book.finish, finish, leftOut) }
    }

    private companion object {
        const val BOOKS = "books"
    }
}
