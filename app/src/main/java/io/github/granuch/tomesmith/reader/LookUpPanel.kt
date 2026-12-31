package io.github.granuch.tomesmith.reader

import android.app.SearchManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager.ResolveInfoFlags
import android.util.Log
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import io.github.granuch.tomesmith.R
import io.github.granuch.tomesmith.dictionary.DictionaryAnswer
import io.github.granuch.tomesmith.dictionary.FoundEntry
import io.github.granuch.tomesmith.dictionary.Meaning
import io.github.granuch.tomesmith.dictionary.MeaningStyle
import io.github.granuch.tomesmith.ui.isLow
import io.github.granuch.tomesmith.dictionary.wordKey
import io.github.granuch.tomesmith.translation.Translated
import io.github.granuch.tomesmith.translation.TranslationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** An app on the phone that takes words. [id] is the same every time. */
class LookUpApp(val id: String, val name: String, val icon: ImageBitmap, val intent: Intent)

/** Dictionaries and translators that are installed; [last] was used before and comes first. */
private fun lookUpApps(context: Context, words: String, last: String?): List<LookUpApp> {
    val manager = context.packageManager
    // In the order in which they are preferred: an app that knows several of them appears once.
    val requests = listOf(
        Intent(Intent.ACTION_PROCESS_TEXT).setType("text/plain").putExtra(Intent.EXTRA_PROCESS_TEXT, words).putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, true),
        Intent(Intent.ACTION_DEFINE).putExtra(Intent.EXTRA_TEXT, words),
        Intent(Intent.ACTION_TRANSLATE).putExtra(Intent.EXTRA_TEXT, words),
        Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, words),
    )
    val known = HashSet<String>()
    return requests.flatMap { request ->
        manager.queryIntentActivities(request, ResolveInfoFlags.of(0)).map { it.activityInfo }
            .filter { it.exported && it.packageName != context.packageName && it.packageName !in known }
            .map {
                val component = ComponentName(it.packageName, it.name)
                LookUpApp(component.flattenToString(), it.loadLabel(manager).toString(), it.loadIcon(manager).toBitmap(ICON, ICON).asImageBitmap(), Intent(request).setComponent(component))
            }
            .also { apps -> apps.mapTo(known) { it.intent.component!!.packageName } }
    }.sortedBy { it.id != last }
}

private const val ICON = 96

/** Whether there is a model at all is known at once; only a translation that takes longer shows that it is coming. */
private const val SHOW_WAITING_MS = 150L

/** What came of looking for [asked]. [answer] is null without a dictionary. */
private class Looked(val asked: String, val answer: DictionaryAnswer?)

/** The sentence around the looked-up [words], which are at that place in it, and a way to [translate] it with other words marked. */
internal class LookedSentence(val text: String, val words: IntRange, val translate: suspend (IntRange) -> Translated?)

private sealed interface Translation {
    /** Not known yet whether there is a model: nothing is shown, so that nothing flickers without one. */
    data object Unknown : Translation

    data object Waiting : Translation

    /** No model for the language of the book. */
    data object None : Translation

    data object Failed : Translation

    class Done(val translated: Translated) : Translation
}

/**
 * Shows what the user's own dictionaries say, and the apps that take words when there is no dictionary or when the user
 * wants them. [onFound] gets the word that was found, and [below] stands under everything with the same word, or null.
 */
@Composable
internal fun LookUpPanel(
    words: String,
    last: String?,
    look: suspend (String) -> DictionaryAnswer?,
    onUsed: (String) -> Unit,
    onClose: () -> Unit,
    onFound: (FoundEntry) -> Unit = {},
    sentence: LookedSentence? = null,
    below: (@Composable (FoundEntry?) -> Unit)? = null,
) {
    var asked by rememberSaveable(words) { mutableStateOf(words) }
    var otherApps by rememberSaveable(words) { mutableStateOf(false) }
    val looked by produceState<Looked?>(null, asked) { value = Looked(asked, look(asked)) }
    val now = looked?.takeIf { it.asked == asked }
    // A phrase that the word stands in comes before the word itself.
    val found = now?.answer?.let { it.phrases + it.found }.orEmpty()
    val latestOnFound by rememberUpdatedState(onFound)
    LaunchedEffect(now) { now?.answer?.first?.let { latestOnFound(it) } }
    // A phrase that was found is marked in the sentence instead of the word alone.
    val mark = found.firstOrNull()?.inSentence ?: sentence?.words
    val translated: (@Composable () -> Unit)? = if (sentence != null && mark != null) ({ SentenceBlock(sentence, mark) }) else null
    if (otherApps || now != null && now.answer == null) return AppsPanel(asked, last, onUsed, onClose, translated, below?.let { { it(null) } })
    val low = isLow()
    val sentenceAt = if (found.firstOrNull()?.inSentence != null) 1 else 0
    val end: @Composable () -> Unit = {
        if (found.isNotEmpty()) below?.invoke(found.first()) else HorizontalDivider()
        TextButton({ otherApps = true }, Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) { Text(stringResource(R.string.look_up_other)) }
    }
    BottomPanel(stringResource(R.string.look_up), onClose) {
        // The words themselves are there at once. The rest comes so quickly that a sign for waiting would only flicker.
        if (found.isEmpty()) WordTitle(asked, null)
        LazyColumn(Modifier.weight(1f, fill = false)) {
            itemsIndexed(found) { index, entry ->
                // The sentence comes before the meanings of the word, because it shows which of them is meant. Only a phrase
                // comes first: the translation often takes its words one by one.
                if (index == 1 && sentenceAt == 1 && translated != null) translated()
                val inText = entry.inText ?: asked.trim()
                WordTitle(entry.word, inText.takeIf { wordKey(it) != wordKey(entry.word) })
                if (index == 0 && sentenceAt == 0 && translated != null) translated()
                entry.entries.forEachIndexed { i, (dictionary, meaning) ->
                    Column(Modifier.padding(start = 24.dp, top = 8.dp, end = 24.dp, bottom = 6.dp)) {
                        // A noun and a verb may have two meanings in one dictionary.
                        if (dictionary != entry.entries.getOrNull(i - 1)?.first) Text(dictionary, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                        SelectionContainer { Text(styled(meaning), Modifier.padding(top = 2.dp), style = MaterialTheme.typography.bodyLarge) }
                    }
                }
            }
            if (found.isEmpty() && now != null) {
                val similar = now.answer?.similar.orEmpty()
                item {
                    Text(
                        text = stringResource(if (similar.isEmpty()) R.string.look_up_unknown else R.string.look_up_similar),
                        modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 10.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                items(similar) { word ->
                    HorizontalDivider()
                    Box(Modifier.fillMaxWidth().clickable(role = Role.Button) { asked = word }.heightIn(min = 48.dp).padding(horizontal = 24.dp), Alignment.CenterStart) { Text(word) }
                }
            }
            if (now != null && translated != null && found.size <= sentenceAt) item { translated() }
            // Sideways it would leave no room for the meaning.
            if (low && now != null) item { Column { end() } }
        }
        if (!low && now != null) end()
    }
}

/** [inText] is the form in the book when it is another one. */
@Composable
private fun WordTitle(word: String, inText: String?) {
    // A phrase and its words in the book may not fit beside each other: then the second goes below, rather than squeezing the first.
    FlowRow(Modifier.padding(start = 24.dp, top = 16.dp, end = 24.dp, bottom = 4.dp), Arrangement.spacedBy(10.dp), itemVerticalAlignment = Alignment.Bottom) {
        Text(word, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
        if (inText != null) Text(stringResource(R.string.look_up_form, inText), Modifier.padding(bottom = 2.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun styled(meaning: Meaning): AnnotatedString {
    val faint = MaterialTheme.colorScheme.onSurfaceVariant
    return remember(meaning, faint) {
        buildAnnotatedString {
            append(meaning.text)
            for (piece in meaning.styles) {
                val style = when (piece.style) {
                    MeaningStyle.BOLD -> SpanStyle(fontWeight = FontWeight.Bold)
                    // The font of the app has no slanted letters, and made up ones are hard to read.
                    MeaningStyle.ITALIC, MeaningStyle.FAINT -> SpanStyle(faint)
                }
                addStyle(style, piece.start, piece.end)
            }
        }
    }
}

/** [translated] stands above the apps, and [below] under them. */
@Composable
private fun AppsPanel(words: String, last: String?, onUsed: (String) -> Unit, onClose: () -> Unit, translated: (@Composable () -> Unit)?, below: (@Composable () -> Unit)?) {
    val context = LocalContext.current
    val low = isLow()
    val apps by produceState<List<LookUpApp>?>(null, words) { value = withContext(Dispatchers.Default) { lookUpApps(context, words, last) } }
    BottomPanel(stringResource(R.string.look_up_in), onClose) {
        Text(stringResource(R.string.look_up_in), Modifier.padding(start = 24.dp, top = 16.dp, end = 24.dp, bottom = 6.dp), style = MaterialTheme.typography.titleSmall)
        if (apps?.isEmpty() == true) Text(stringResource(R.string.look_up_nothing), Modifier.padding(start = 24.dp, top = 6.dp, end = 24.dp, bottom = 20.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        LazyColumn(Modifier.weight(1f, fill = false).padding(bottom = 8.dp)) {
            if (translated != null) item(key = "sentence") { translated() }
            items(apps.orEmpty(), key = { it.id }) { app ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(role = Role.Button) {
                            try {
                                context.startActivity(app.intent)
                                onUsed(app.id)
                                onClose()
                            } catch (e: ActivityNotFoundException) {
                                failed(context, e)
                            } catch (e: SecurityException) {
                                failed(context, e)
                            }
                        }
                        .heightIn(min = 52.dp)
                        .padding(horizontal = 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Image(app.icon, null, Modifier.size(32.dp))
                    Text(app.name)
                }
            }
            if (low && apps?.isNotEmpty() == true && below != null) item { Column { below() } }
        }
        // Without an app nothing can be looked up, and so nothing is kept.
        if (!low && apps?.isNotEmpty() == true) below?.invoke()
    }
}

/** The sentence of the book with the looked-up words, and below it, when there is a model for its language, its translation. */
@Composable
private fun SentenceBlock(sentence: LookedSentence, mark: IntRange) {
    val state by produceState<Translation>(Translation.Unknown, sentence, mark) {
        val slow = launch {
            delay(SHOW_WAITING_MS)
            if (value == Translation.Unknown) value = Translation.Waiting
        }
        value = try {
            sentence.translate(mark)?.let { Translation.Done(it) } ?: Translation.None
        } catch (e: TranslationException) {
            Log.w("LookUpPanel", "The sentence was not translated", e)
            Translation.Failed
        }
        slow.cancel()
    }
    // Without a model nothing changes: the sentence is in the book anyway.
    if (state == Translation.None || state == Translation.Unknown) return
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val strong = MaterialTheme.colorScheme.onSurface
    Column(Modifier.padding(start = 24.dp, top = 14.dp, end = 24.dp, bottom = 10.dp), Arrangement.spacedBy(6.dp)) {
        Text(stringResource(R.string.translation_sentence), color = muted, style = MaterialTheme.typography.bodySmall)
        Text(marked(sentence.text, mark, SpanStyle(color = strong)), color = muted, style = MaterialTheme.typography.bodyMedium)
        when (val now = state) {
            Translation.Waiting -> Text(stringResource(R.string.translation_working), color = muted, style = MaterialTheme.typography.bodySmall)
            Translation.Failed -> Text(stringResource(R.string.translation_failed), color = muted, style = MaterialTheme.typography.bodySmall)
            is Translation.Done -> SelectionContainer {
                Text(marked(now.translated.text, now.translated.marked, SpanStyle(fontWeight = FontWeight.Bold)), style = MaterialTheme.typography.bodyLarge)
            }
            Translation.None, Translation.Unknown -> Unit
        }
    }
}

/** [text] with [style] from the first to the last place of [range], if there is one. */
private fun marked(text: String, range: IntRange?, style: SpanStyle): AnnotatedString = buildAnnotatedString {
    append(text)
    if (range != null && range.first >= 0 && range.last < text.length && !range.isEmpty()) addStyle(style, range.first, range.last + 1)
}

/** Whether this [word] and those that come later are put into the user's own list. */
@Composable
internal fun KeepWordSwitch(word: String, withMeaning: Boolean, on: Boolean, onChange: (Boolean) -> Unit) {
    HorizontalDivider()
    Row(
        modifier = Modifier.fillMaxWidth().toggleable(on, role = Role.Switch, onValueChange = onChange).padding(horizontal = 24.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.words_keep), style = MaterialTheme.typography.bodyLarge)
            Text(
                text = if (on) stringResource(if (withMeaning) R.string.words_keep_meaning else R.string.words_keep_on, word) else stringResource(R.string.words_keep_off),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Switch(checked = on, onCheckedChange = null)
    }
}

private fun failed(context: Context, reason: Exception) {
    Log.w("LookUpPanel", "The app did not open", reason)
    Toast.makeText(context, R.string.app_did_not_open, Toast.LENGTH_LONG).show()
}
