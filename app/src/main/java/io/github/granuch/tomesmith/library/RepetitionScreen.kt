package io.github.granuch.tomesmith.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.granuch.tomesmith.R
import io.github.granuch.tomesmith.translation.Translated
import io.github.granuch.tomesmith.ui.ActionButton
import io.github.granuch.tomesmith.ui.MenuButton
import io.github.granuch.tomesmith.ui.ScreenHeader

/** One word after the other: first its sentence, then, after a tap, its meaning and the sentence in the user's language. [today] says whether these are the words of today. */
@Composable
fun RepetitionScreen(state: RepetitionState, today: Boolean, onShow: () -> Unit, onAnswer: (Recall) -> Unit, onUndo: () -> Unit, onBack: () -> Unit, contentPadding: PaddingValues) {
    Column(Modifier.fillMaxSize().padding(top = contentPadding.calculateTopPadding(), bottom = contentPadding.calculateBottomPadding())) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            MenuButton(R.drawable.ic_back, R.string.back, onBack)
            ScreenHeader(stringResource(R.string.repeat), Modifier.weight(1f), if (state.card != null) stringResource(R.string.repeat_left, state.left) else null)
            if (state.undoable) TextButton(onUndo, Modifier.padding(end = 8.dp)) { Text(stringResource(R.string.repeat_undo)) }
        }
        if (!state.ready) return@Column
        val card = state.card ?: return@Column Done(state.answered, today, onBack)
        val muted = MaterialTheme.colorScheme.onSurfaceVariant
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp), Arrangement.spacedBy(14.dp)) {
            Text(card.book.title, Modifier.padding(top = 12.dp), color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium)
            // Like in the list of words: the sentence quiet, the word strong. A bold sentence would hide the word.
            SelectionContainer { Text(marked(card.word), color = muted, style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Normal)) }
            if (state.shown) {
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                Text(card.word.word, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                SelectionContainer {
                    Text(card.word.meaning ?: stringResource(R.string.repeat_no_meaning), color = if (card.word.meaning == null) muted else MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyLarge)
                }
                when (val translation = state.translation) {
                    is CardTranslation.Done -> SelectionContainer { Text(marked(translation.translated), color = muted, style = MaterialTheme.typography.bodyLarge) }
                    CardTranslation.Waiting -> Text(stringResource(R.string.translation_working), color = muted, style = MaterialTheme.typography.bodySmall)
                    CardTranslation.Failed -> Text(stringResource(R.string.translation_failed), color = muted, style = MaterialTheme.typography.bodySmall)
                    CardTranslation.None -> Unit
                }
            }
        }
        Box(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp)) {
            if (!state.shown) {
                ActionButton(stringResource(R.string.repeat_show), onShow, Modifier.fillMaxWidth())
            } else {
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
                    val wide = Modifier.weight(1f).heightIn(min = 48.dp)
                    // Three in a row leave little room with a large font: less space inside, so that the words stay whole.
                    val inside = PaddingValues(horizontal = 6.dp, vertical = 8.dp)
                    OutlinedButton({ onAnswer(Recall.FORGOT) }, wide, shape = MaterialTheme.shapes.small, contentPadding = inside) { Text(stringResource(R.string.repeat_forgot), maxLines = 1) }
                    OutlinedButton({ onAnswer(Recall.HARD) }, wide, shape = MaterialTheme.shapes.small, contentPadding = inside) { Text(stringResource(R.string.repeat_hard), maxLines = 1) }
                    Button({ onAnswer(Recall.KNOW) }, wide, shape = MaterialTheme.shapes.small, contentPadding = inside) { Text(stringResource(R.string.repeat_know), maxLines = 1) }
                }
            }
        }
    }
}

@Composable
private fun Done(answered: Int, today: Boolean, onBack: () -> Unit) {
    Column(Modifier.padding(horizontal = 24.dp, vertical = 16.dp), Arrangement.spacedBy(16.dp)) {
        Text(stringResource(if (!today) R.string.repeat_done_set else if (answered == 0) R.string.repeat_nothing else R.string.repeat_done), style = MaterialTheme.typography.titleMedium)
        if (answered > 0) Text(stringResource(R.string.repeat_done_count, answered), color = MaterialTheme.colorScheme.onSurfaceVariant)
        ActionButton(stringResource(R.string.back), onBack)
    }
}

/** The translated sentence with the words of the book in bold, when the engine has kept their place. */
@Composable
private fun marked(translated: Translated): AnnotatedString = buildAnnotatedString {
    append(translated.text)
    translated.marked?.let { addStyle(SpanStyle(MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.SemiBold), it.first, it.last + 1) }
}
