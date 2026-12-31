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
 * words are read, and [undoable] says whether there is an answer to take back.
 */
data class RepetitionState(
    val card: BookWord? = null,
    val shown: Boolean = false,
    val answered: Int = 0,
    val left: Int = 0,
    val translation: CardTranslation = CardTranslation.Waiting,
    val ready: Boolean = false,
    val undoable: Boolean = false,
)

/**
 * Repeats the words of [set] among those that [query] finds, as the list of words does, in turn or [mixed], with at most
 * [perDay] new words for today. Answers are written in [writes], which outlives the screen, so that leaving at once
 * loses nothing.
 */
class RepetitionViewModel(
    query: String,
    set: RepeatSet,
    mixed: Boolean,
    perDay: Int?,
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
    private var writing: Job? = null

    /** What was before an answer: the [queue] behind the card of [item], and [review]. The answer is in the database if it was [written]. */
    private class Step(val item: BookWord, val queue: List<BookWord>, val review: WordReviewEntity?, val written: Boolean)

    private val steps = ArrayList<Step>()

    init {
        viewModelScope.launch {
            val words = bookWords(library, notes).first().only(query)
            notes.reviews().first().associateByTo(reviews) { it.wordId }
            val chosen = wordsToRepeat(set, words, reviews, perDay, now(), zone)
            queue += if (mixed) chosen.shuffled() else chosen
            next()
        }
    }

    fun show() = _state.update { it.copy(shown = true) }

    fun answer(recall: Recall) {
        val item = _state.value.card ?: return
        val review = reviewAfter(item.word.id, reviews[item.word.id], recall, now(), zone)
        steps += Step(item, queue.toList(), reviews[item.word.id], written = review != null)
        if (review != null) {
            reviews[item.word.id] = review
            write { notes.setReview(review) }
        }
        answered++
        // A forgotten word comes once more at the end.
        if (recall == Recall.FORGOT) queue.addLast(item)
        next()
    }

    /** Takes the last answer back: its word is shown again, and comes on the day on which it came before. */
    fun undo() {
        val step = steps.removeLastOrNull() ?: return
        val id = step.item.word.id
        if (step.review == null) reviews -= id else reviews[id] = step.review
        if (step.written) write { if (step.review == null) notes.removeReview(id) else notes.setReview(step.review) }
        queue.clear()
        queue += step.queue
        answered--
        show(step.item, shown = true)
    }

    /** One after the other: an answer that is written after the next one, or after it was taken back, would win. */
    private fun write(action: suspend () -> Unit) {
        val before = writing
        writing = writes.launch {
            before?.join()
            action()
        }
    }

    private fun next() = show(queue.removeFirstOrNull(), shown = false)

    private fun show(item: BookWord?, shown: Boolean) {
        translating?.cancel()
        _state.value = RepetitionState(item, shown, answered, queue.size + if (item == null) 0 else 1, CardTranslation.Waiting, ready = true, undoable = steps.isNotEmpty())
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
