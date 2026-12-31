package io.github.granuch.tomesmith.reader

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.granuch.tomesmith.book.BookText
import io.github.granuch.tomesmith.book.FoundWord
import io.github.granuch.tomesmith.data.BookReviewEntity
import io.github.granuch.tomesmith.data.BookmarkEntity
import io.github.granuch.tomesmith.data.LibraryDao
import io.github.granuch.tomesmith.data.NotesDao
import io.github.granuch.tomesmith.data.QuoteColor
import io.github.granuch.tomesmith.data.QuoteEntity
import io.github.granuch.tomesmith.data.WordEntity
import io.github.granuch.tomesmith.dictionary.DictionaryAnswer
import io.github.granuch.tomesmith.dictionary.DictionaryStore
import io.github.granuch.tomesmith.dictionary.FoundEntry
import io.github.granuch.tomesmith.settings.SettingsStore
import io.github.granuch.tomesmith.translation.Translated
import io.github.granuch.tomesmith.translation.TranslationException
import io.github.granuch.tomesmith.translation.Translator
import java.io.File
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** What the user has left in the open book. [author], [bookId] and [cover] go with a shared quote; [lookUpApp] was used last. */
data class BookNotes(
    val bookmarks: List<BookmarkEntity> = emptyList(),
    val quotes: List<QuoteEntity> = emptyList(),
    val author: String? = null,
    val lookUpApp: String? = null,
    val bookId: Long = 0,
    val cover: File? = null,
    val review: BookReviewEntity? = null,
    /** Whether a word is kept when it is looked up. */
    val keepWords: Boolean = true,
)

/** Where words are: characters of the text, or a page of a PDF and its [letters]. */
data class QuotePlace(val start: Int, val end: Int, val letters: TextRange? = null)

val Selection.place: QuotePlace get() = if (page == null) QuotePlace(range.start, range.end) else QuotePlace(page, page + 1, range)

val QuoteEntity.place: QuotePlace get() = QuotePlace(startOffset, endOffset, if (startLetter == null || endLetter == null) null else TextRange(startLetter, endLetter))

interface NoteActions {
    /** Puts a bookmark on [page] or takes it away. [text] is null for a book without text. */
    fun toggleBookmark(page: Page, text: BookText?)

    fun removeBookmark(id: Long)

    fun saveQuote(place: QuotePlace, words: String, note: String?)

    /** An empty note is the same as none. */
    fun setNote(id: Long, note: String)

    /** New quotes get the same color from now on. */
    fun setColor(id: Long, color: QuoteColor)

    fun removeQuote(id: Long)

    fun usedToLookUp(app: String)

    fun setKeepWords(on: Boolean)

    /** Puts a word that is looked up into the user's own list, once for every book. [entry] is what a dictionary knows about it. */
    fun keepWord(place: QuotePlace, found: FoundWord, entry: FoundEntry? = null)

    /** Takes the word at this place away again, if [keepWord] has just added it. */
    fun dropWord(place: QuotePlace)

    /** What the user's own dictionaries say. Null when there are none. [context] is the word in its sentence, where phrases around it are looked for. */
    suspend fun look(words: String, language: String?, context: FoundWord? = null): DictionaryAnswer?

    /**
     * [sentence] in the language of the user, with the words from [start] up to [end] marked. Null without a model that
     * translates from [language]. Throws [TranslationException] when the engine fails.
     */
    suspend fun translate(language: String?, sentence: String, start: Int, end: Int): Translated?

    /** What the user thinks of the whole book. Null takes the rating away. */
    fun rate(rating: Int?)

    /** An empty review is the same as none. */
    fun review(words: String)
}

class NotesViewModel(
    private val bookId: Long,
    private val notes: NotesDao,
    library: LibraryDao,
    private val settings: SettingsStore,
    private val dictionaries: DictionaryStore,
    private val translator: Translator,
    coverFile: (String) -> File,
) : ViewModel(), NoteActions {
    val state: StateFlow<BookNotes> = combine(notes.bookmarks(bookId), notes.quotes(bookId), library.shownBook(bookId), settings.lookUpApp, notes.review(bookId)) { bookmarks, quotes, book, app, review ->
        BookNotes(bookmarks, quotes, book?.authors, app, bookId, book?.coverFile?.let(coverFile), review)
    }.combine(settings.keepWords) { notes, keep -> notes.copy(keepWords = keep) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), BookNotes())

    override fun toggleBookmark(page: Page, text: BookText?) {
        viewModelScope.launch {
            notes.toggle(BookmarkEntity(bookId = bookId, charOffset = page.start, excerpt = text?.excerpt(page.start).orEmpty(), createdAt = System.currentTimeMillis()), page.end)
        }
    }

    override fun removeBookmark(id: Long) {
        viewModelScope.launch { notes.removeBookmark(id) }
    }

    override fun saveQuote(place: QuotePlace, words: String, note: String?) {
        val text = words.trim()
        // A selected picture has no words to keep.
        if (text.isEmpty()) return
        val quote = QuoteEntity(
            bookId = bookId, startOffset = place.start, endOffset = place.end, text = text, note = note?.trim()?.ifEmpty { null },
            createdAt = System.currentTimeMillis(), startLetter = place.letters?.start, endLetter = place.letters?.end,
        )
        viewModelScope.launch { notes.save(quote.copy(color = settings.quoteColor.first())) }
    }

    override fun setNote(id: Long, note: String) {
        viewModelScope.launch { notes.setNote(id, note.trim().ifEmpty { null }) }
    }

    override fun setColor(id: Long, color: QuoteColor) {
        viewModelScope.launch {
            notes.setColor(id, color)
            settings.setQuoteColor(color)
        }
    }

    override fun removeQuote(id: Long) {
        viewModelScope.launch { notes.removeQuote(id) }
    }

    override fun usedToLookUp(app: String) {
        viewModelScope.launch { settings.setLookUpApp(app) }
    }

    override fun setKeepWords(on: Boolean) {
        viewModelScope.launch { settings.setKeepWords(on) }
    }

    /** The word that was added last, and where. */
    private var kept: Pair<QuotePlace, Long>? = null

    override fun keepWord(place: QuotePlace, found: FoundWord, entry: FoundEntry?) {
        val word = WordEntity(
            bookId = bookId, word = entry?.word ?: found.word, meaning = entry?.short, sentence = found.sentence,
            // A phrase is kept with all of its words in the sentence.
            foundAt = entry?.inSentence?.first ?: found.at, foundLength = entry?.inSentence?.let { it.last + 1 - it.first } ?: found.word.length,
            startOffset = place.start, endOffset = place.end, startLetter = place.letters?.start, endLetter = place.letters?.end, createdAt = System.currentTimeMillis(),
        )
        viewModelScope.launch { kept = notes.keep(word)?.let { place to it } }
    }

    override fun dropWord(place: QuotePlace) {
        viewModelScope.launch {
            kept?.takeIf { it.first == place }?.let { notes.removeWord(it.second) }
            kept = null
        }
    }

    override suspend fun look(words: String, language: String?, context: FoundWord?): DictionaryAnswer? = dictionaries.look(words, language, context)

    override suspend fun translate(language: String?, sentence: String, start: Int, end: Int): Translated? = translator.translate(language, sentence, start, end)

    override fun rate(rating: Int?) {
        viewModelScope.launch { notes.rate(bookId, rating, System.currentTimeMillis()) }
    }

    override fun review(words: String) {
        viewModelScope.launch { notes.review(bookId, words, System.currentTimeMillis()) }
    }
}

/** Whether [page] has a bookmark. */
fun hasBookmark(bookmarks: List<BookmarkEntity>, page: Page?): Boolean = page != null && bookmarks.any { it.charOffset >= page.start && it.charOffset < page.end }

/** The words of a quote in the form in which they are sent to others. */
fun sharedQuote(words: String, title: String, author: String?): String = "\u201C$words\u201D\n\n" + listOfNotNull(author, title).joinToString(", ")
