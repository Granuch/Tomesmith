package io.github.granuch.tomesmith.library

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.granuch.tomesmith.data.LibraryDao
import io.github.granuch.tomesmith.data.NotesDao
import io.github.granuch.tomesmith.data.WordReviewEntity
import io.github.granuch.tomesmith.translation.Translated
import io.github.granuch.tomesmith.translation.TranslationException
import io.github.granuch.tomesmith.translation.Translator
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The sentence of a card in the language of the user. */
sealed interface CardTranslation {
    data object Waiting : CardTranslation

    /** No model for the language of the book. */
    data object None : CardTranslation

    data object Failed : CardTranslation

    data class Done(val translated: Translated) : CardTranslation
}

/**
 * The repetition as it is now: the [card] that is shown, or null at the end, whether its meaning is [shown], how
 * many words were [answered] and how many are [left], the card that is shown included. [ready] is false while the
 * words are read.
 */
data class RepetitionState(
    val card: BookWord? = null,
    val shown: Boolean = false,
    val answered: Int = 0,
    val left: Int = 0,
    val translation: CardTranslation = CardTranslation.Waiting,
    val ready: Boolean = false,
)

/**
 * Repeats the words of today among those that [query] finds, as the list of words does. Answers are written in
 * [writes], which outlives the screen, so that leaving at once loses nothing.
 */
class RepetitionViewModel(
    query: String,
    library: LibraryDao,
    private val notes: NotesDao,
    private val translator: Translator,
    private val writes: CoroutineScope,
    private val now: () -> Long = System::currentTimeMillis,
    private val zone: ZoneId = ZoneId.systemDefault(),
) : ViewModel() {
    private val _state = MutableStateFlow(RepetitionState())
    val state: StateFlow<RepetitionState> = _state.asStateFlow()

    private val queue = ArrayDeque<BookWord>()
    private val reviews = HashMap<Long, WordReviewEntity>()
    private var answered = 0
    private var translating: Job? = null

    init {
        viewModelScope.launch {
            val words = bookWords(library, notes).first().only(query)
            notes.reviews().first().associateByTo(reviews) { it.wordId }
            val time = now()
            val due = words.filter { isDue(reviews[it.word.id], time, zone) }
            // Words that came before go first, the longest waiting first; then the new ones in the order in which they were kept.
            queue += due.filter { it.word.id in reviews }.sortedBy { reviews.getValue(it.word.id).dueAt }
            queue += due.filter { it.word.id !in reviews }.sortedBy { it.word.createdAt }
            next()
        }
    }

    fun show() = _state.update { it.copy(shown = true) }

    fun answer(recall: Recall) {
        val item = _state.value.card ?: return
        val review = nextReview(item.word.id, reviews[item.word.id], recall, now(), zone)
        reviews[item.word.id] = review
        writes.launch { notes.setReview(review) }
        answered++
        // A forgotten word comes once more at the end.
        if (recall == Recall.FORGOT) queue.addLast(item)
        next()
    }

    private fun next() {
        translating?.cancel()
        val item = queue.removeFirstOrNull()
        _state.value = RepetitionState(item, false, answered, queue.size + if (item == null) 0 else 1, CardTranslation.Waiting, ready = true)
        if (item == null) return
        // While the user remembers, the sentence is translated already.
        translating = viewModelScope.launch {
            val word = item.word
            val translation = try {
                translator.translate(item.book.language, word.sentence, word.foundAt, word.foundAt + word.foundLength)?.let { CardTranslation.Done(it) } ?: CardTranslation.None
            } catch (e: TranslationException) {
                Log.w("RepetitionViewModel", "The sentence of a card was not translated", e)
                CardTranslation.Failed
            }
            _state.update { if (it.card == item) it.copy(translation = translation) else it }
        }
    }
}
