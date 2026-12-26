package io.github.granuch.tomesmith.library

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import io.github.granuch.tomesmith.R
import io.github.granuch.tomesmith.data.WordEntity
import io.github.granuch.tomesmith.dictionary.DictionaryAnswer
import io.github.granuch.tomesmith.reader.LookUpPanel
import io.github.granuch.tomesmith.ui.MenuButton
import io.github.granuch.tomesmith.ui.ScreenHeader
import io.github.granuch.tomesmith.ui.dateOf
import java.time.Instant
import java.time.ZoneId

/** The words that were looked up, like a dictionary of one's own. [tabs] lead to the quotes. */
@Composable
fun WordsScreen(all: List<BookWord>, onChoose: (Long) -> Unit, tabs: @Composable () -> Unit, contentPadding: PaddingValues) {
    val direction = LocalLayoutDirection.current
    val query = rememberTextFieldState()
    var searching by rememberSaveable { mutableStateOf(false) }
    BackHandler(enabled = searching) { searching = false }
    val wanted = if (searching) query.text.toString() else ""
    val shown = remember(all, wanted) { all.only(wanted) }
    Column(Modifier.fillMaxSize().padding(start = contentPadding.calculateStartPadding(direction), top = contentPadding.calculateTopPadding(), end = contentPadding.calculateEndPadding(direction))) {
        if (searching) SearchRow(query, stringResource(R.string.words_search), onClose = { searching = false }) else Row(verticalAlignment = Alignment.CenterVertically) {
            ScreenHeader(stringResource(R.string.words), Modifier.weight(1f).padding(start = 20.dp), if (shown.isNotEmpty()) shown.size.toString() else null)
            if (all.isNotEmpty()) MenuButton(R.drawable.ic_search, R.string.words_search, { searching = true })
        }
        tabs()
        if (shown.isEmpty()) Text(stringResource(if (all.isEmpty()) R.string.no_words else R.string.search_nothing), Modifier.padding(horizontal = 20.dp, vertical = 12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = contentPadding.calculateBottomPadding() + 24.dp)) {
            items(shown, key = { it.word.id }) { item -> WordRow(item) { onChoose(item.word.id) } }
        }
    }
}

@Composable
private fun WordRow(item: BookWord, onClick: () -> Unit) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.clickable(onClick = onClick).padding(horizontal = 20.dp)) {
        Text(item.word.word, Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleMedium)
        item.word.meaning?.let { Text(it, style = MaterialTheme.typography.bodyLarge) }
        Text(marked(item.word), Modifier.padding(top = 5.dp), color = muted)
        Row(Modifier.padding(top = 6.dp, bottom = 12.dp), Arrangement.spacedBy(12.dp)) {
            val style = MaterialTheme.typography.labelMedium
            Text(item.book.title, Modifier.weight(1f), color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis, style = style)
            Text(dateOf(Instant.ofEpochMilli(item.word.createdAt).atZone(ZoneId.systemDefault()).toLocalDate()), color = muted, style = style)
        }
        HorizontalDivider()
    }
}

/** The sentence, with the word standing out. */
@Composable
private fun marked(word: WordEntity): AnnotatedString {
    val style = SpanStyle(MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.SemiBold)
    return buildAnnotatedString {
        append(word.sentence.substring(0, word.foundAt))
        withStyle(style) { append(word.found) }
        append(word.sentence.substring(word.foundAt + word.foundLength))
    }
}

/** A word can be changed to the form of a dictionary, and it can get a meaning. [onOpen] is null when its book is gone. */
@Composable
fun WordScreen(
    item: BookWord,
    lookUpApp: String?,
    look: suspend (String) -> DictionaryAnswer?,
    onLookedUp: (String) -> Unit,
    onSave: (word: String, meaning: String) -> Unit,
    onOpen: (() -> Unit)?,
    onRemove: () -> Unit,
    onBack: () -> Unit,
) {
    val word = rememberTextFieldState(item.word.word)
    val meaning = rememberTextFieldState(item.word.meaning.orEmpty())
    var lookingUp by rememberSaveable { mutableStateOf(false) }
    var asking by rememberSaveable { mutableStateOf(false) }
    val changed = word.text.toString() != item.word.word || meaning.text.toString() != item.word.meaning.orEmpty()
    Box(Modifier.fillMaxSize()) {
        // The insets include the keyboard.
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            FormHeader(stringResource(R.string.word), changed, valid = word.text.isNotBlank(), onSave = { onSave(word.text.toString(), meaning.text.toString()) }, onBack = onBack)
            HorizontalDivider()
            Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp), Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(word, Modifier.fillMaxWidth().padding(top = 16.dp), label = { Text(stringResource(R.string.word)) })
                OutlinedTextField(
                    state = meaning,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.word_meaning)) },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                )
                val muted = MaterialTheme.colorScheme.onSurfaceVariant
                Text(marked(item.word), Modifier.padding(top = 8.dp), color = muted, style = MaterialTheme.typography.bodyLarge)
                Column {
                    Text(listOfNotNull(item.book.title, item.book.authors).joinToString(", "), color = muted, style = MaterialTheme.typography.bodySmall)
                    if (onOpen == null) Text(stringResource(R.string.quotes_book_gone), color = muted, style = MaterialTheme.typography.bodySmall)
                }
                Column(Modifier.padding(bottom = 16.dp)) {
                    // Whoever leaves for the book would lose what is not saved yet.
                    if (onOpen != null) Action(R.string.word_open, enabled = !changed, onOpen)
                    Action(R.string.word_look_up) { lookingUp = true }
                    Action(R.string.word_delete) { if (item.word.meaning == null) onRemove() else asking = true }
                }
            }
        }
        if (lookingUp) {
            BackHandler { lookingUp = false }
            LookUpPanel(word.text.toString(), lookUpApp, look, onLookedUp, onClose = { lookingUp = false }) { entry ->
                // What the user has written is never replaced.
                val short = entry?.short
                if (short != null && meaning.text.isBlank()) {
                    HorizontalDivider()
                    TextButton({ meaning.setTextAndPlaceCursorAtEnd(short); lookingUp = false }, Modifier.padding(horizontal = 12.dp)) { Text(stringResource(R.string.word_use_meaning)) }
                }
            }
        }
    }
    if (!asking) return
    AlertDialog(
        onDismissRequest = { asking = false },
        confirmButton = { TextButton({ asking = false; onRemove() }) { Text(stringResource(R.string.delete)) } },
        dismissButton = { TextButton({ asking = false }) { Text(stringResource(R.string.cancel)) } },
        text = { Text(stringResource(R.string.word_delete_text), color = MaterialTheme.colorScheme.onSurface) },
    )
}

@Composable
private fun Action(name: Int, enabled: Boolean = true, onClick: () -> Unit) = TextButton(onClick, enabled = enabled, contentPadding = PaddingValues(0.dp)) { Text(stringResource(name)) }
