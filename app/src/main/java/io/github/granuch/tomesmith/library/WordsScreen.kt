package io.github.granuch.tomesmith.library

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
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
import io.github.granuch.tomesmith.data.WordReviewEntity
import io.github.granuch.tomesmith.dictionary.DictionaryAnswer
import io.github.granuch.tomesmith.reader.LookUpPanel
import io.github.granuch.tomesmith.ui.ActionButton
import io.github.granuch.tomesmith.ui.MenuButton
import io.github.granuch.tomesmith.ui.ScreenHeader
import io.github.granuch.tomesmith.ui.dateOf
import io.github.granuch.tomesmith.ui.shareFile
import java.io.File
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.launch

/**
 * The words that were looked up, like a dictionary of one's own. [tabs] lead to the quotes. [onRepeat] repeats the
 * words of today among those that the search finds; [forAnki] makes a file of the words that are shown.
 */
@Composable
fun WordsScreen(
    state: WordsState,
    onChoose: (Long) -> Unit,
    onRepeat: (query: String) -> Unit,
    forAnki: suspend (List<BookWord>) -> String,
    tabs: @Composable () -> Unit,
    contentPadding: PaddingValues,
) {
    val all = state.words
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
            if (all.isNotEmpty()) AnkiButton(shown, forAnki)
        }
        tabs()
        if (shown.isNotEmpty()) RepeatRow(shown, state.reviews) { onRepeat(wanted) }
        if (shown.isEmpty()) Text(stringResource(if (all.isEmpty()) R.string.no_words else R.string.search_nothing), Modifier.padding(horizontal = 20.dp, vertical = 12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = contentPadding.calculateBottomPadding() + 24.dp)) {
            items(shown, key = { it.word.id }) { item -> WordRow(item) { onChoose(item.word.id) } }
        }
    }
}

/** How many of the [shown] words come today, and a button to repeat them; or when the next ones come. */
@Composable
private fun RepeatRow(shown: List<BookWord>, reviews: Map<Long, WordReviewEntity>, onRepeat: () -> Unit) {
    val zone = ZoneId.systemDefault()
    // Once for the screen: a new day comes only with a new look at the list.
    val now = remember(shown, reviews) { System.currentTimeMillis() }
    val due = remember(shown, reviews, now) { shown.count { isDue(reviews[it.word.id], now, zone) } }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.padding(start = 20.dp, top = 8.dp, end = 20.dp, bottom = 12.dp), Arrangement.spacedBy(8.dp)) {
        if (due > 0) {
            ActionButton(stringResource(R.string.words_repeat, due), onRepeat)
            Text(stringResource(R.string.words_repeat_about), color = muted, style = MaterialTheme.typography.bodySmall)
        } else {
            val next = shown.mapNotNull { reviews[it.word.id]?.dueAt }.minOrNull()
            val text = next?.let { stringResource(R.string.words_next_due, dateOf(Instant.ofEpochMilli(it).atZone(zone).toLocalDate())) } ?: stringResource(R.string.words_nothing_due)
            Text(text, color = muted)
        }
    }
    HorizontalDivider()
}

/** Hands [shown] to Anki as a file, or saves it. Translating the sentences can take some seconds, so a window says that it is working. */
@Composable
private fun AnkiButton(shown: List<BookWord>, forAnki: suspend (List<BookWord>) -> String) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var choosing by remember { mutableStateOf(false) }
    var working by remember { mutableStateOf(false) }
    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(PLAIN_TEXT)) { target ->
        if (target != null) scope.launch {
            working = true
            val saved = try {
                writeExport(context, target, forAnki(shown))
            } finally {
                working = false
            }
            Toast.makeText(context, if (saved) R.string.words_anki_saved else R.string.words_anki_not_saved, Toast.LENGTH_LONG).show()
        }
    }
    if (working) {
        AlertDialog(onDismissRequest = {}, confirmButton = {}, text = { Text(stringResource(R.string.words_anki_working), color = MaterialTheme.colorScheme.onSurface) })
    }
    Box {
        MenuButton(R.drawable.ic_share, R.string.words_anki, { choosing = true })
        DropdownMenu(choosing, onDismissRequest = { choosing = false }) {
            DropdownMenuItem(text = { Text(stringResource(R.string.words_anki_share)) }, onClick = {
                choosing = false
                scope.launch {
                    working = true
                    val text = try {
                        forAnki(shown)
                    } finally {
                        working = false
                    }
                    shareFile(context, R.string.words_anki_not_saved) { folder -> File(folder, ANKI_FILE).apply { writeText(text) } to PLAIN_TEXT }
                }
            })
            DropdownMenuItem(text = { Text(stringResource(R.string.words_anki_save)) }, onClick = { choosing = false; saver.launch(ANKI_FILE) })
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
internal fun marked(word: WordEntity): AnnotatedString {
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
