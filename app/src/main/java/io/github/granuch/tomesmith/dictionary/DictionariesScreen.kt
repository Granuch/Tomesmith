package io.github.granuch.tomesmith.dictionary

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.granuch.tomesmith.R
import io.github.granuch.tomesmith.ui.ActionButton
import io.github.granuch.tomesmith.ui.MenuButton
import io.github.granuch.tomesmith.ui.ScreenHeader
import io.github.granuch.tomesmith.ui.browse
import java.io.IOException

private const val FREE_ONES = "https://github.com/Granuch/Tomesmith/blob/master/docs/DICTIONARIES.md"

/** The dictionaries that the user has added, in the order in which they answer. */
@Composable
fun DictionariesScreen(
    dictionaries: List<Dictionary>,
    adding: Adding,
    onAdd: () -> Unit,
    onOn: (String, Boolean) -> Unit,
    onFirst: (String) -> Unit,
    onRemove: (String) -> Unit,
    onCloseProblem: () -> Unit,
    onBack: () -> Unit,
    contentPadding: PaddingValues,
) {
    var chosen by rememberSaveable { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    dictionaries.find { it.id == chosen }?.let { one ->
        val close = { chosen = null }
        AboutDictionary(one, first = one == dictionaries.first(), onFirst = { close(); onFirst(one.id) }, onRemove = { close(); onRemove(one.id) }, onClose = close)
    }
    if (adding is Adding.Failed) {
        AlertDialog(
            onDismissRequest = onCloseProblem,
            confirmButton = { TextButton(onCloseProblem) { Text(stringResource(R.string.close)) } },
            title = { Text(stringResource(R.string.dictionary_not_added)) },
            text = { Text(stringResource(adding.problem.message), color = MaterialTheme.colorScheme.onSurface) },
        )
    }
    Column(Modifier.fillMaxSize().padding(top = contentPadding.calculateTopPadding())) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            MenuButton(R.drawable.ic_back, R.string.back, onBack)
            ScreenHeader(stringResource(R.string.dictionaries), Modifier.padding(end = 20.dp))
        }
        LazyColumn(contentPadding = PaddingValues(bottom = contentPadding.calculateBottomPadding() + 24.dp)) {
            val muted = @Composable { MaterialTheme.colorScheme.onSurfaceVariant }
            item(key = "about") { Text(stringResource(R.string.dictionaries_about), Modifier.padding(start = 20.dp, top = 4.dp, end = 20.dp, bottom = 16.dp), color = muted()) }
            items(dictionaries, key = { it.id }) { one ->
                HorizontalDivider()
                Row(
                    modifier = Modifier.fillMaxWidth().clickable(role = Role.Button) { chosen = one.id }.heightIn(min = 72.dp).padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(one.name, style = MaterialTheme.typography.bodyLarge)
                        Text(size(one), color = muted(), style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(one.on, { onOn(one.id, it) }, Modifier.semantics { contentDescription = one.name })
                }
            }
            item(key = "add") {
                HorizontalDivider()
                Column(Modifier.padding(horizontal = 20.dp, vertical = 18.dp), Arrangement.spacedBy(12.dp)) {
                    ActionButton(stringResource(R.string.dictionary_add), onAdd, enabled = adding !is Adding.Working)
                    if (adding is Adding.Working) Text(if (adding.words == 0) stringResource(R.string.please_wait) else stringResource(R.string.dictionary_adding, adding.words))
                    Text(stringResource(R.string.dictionary_files), color = muted())
                    TextButton({ browse(context, FREE_ONES) }, contentPadding = PaddingValues(0.dp)) { Text(stringResource(R.string.dictionary_where)) }
                }
            }
        }
    }
}

@Composable
private fun size(one: Dictionary): String {
    val megabytes = (one.bytes / (1024 * 1024)).toInt().coerceAtLeast(1)
    return if (one.forms > 0) stringResource(R.string.dictionary_size_forms, one.words, megabytes) else stringResource(R.string.dictionary_size, one.words, megabytes)
}

@Composable
private fun AboutDictionary(one: Dictionary, first: Boolean, onFirst: () -> Unit, onRemove: () -> Unit, onClose: () -> Unit) = AlertDialog(
    onDismissRequest = onClose,
    confirmButton = { TextButton(onClose) { Text(stringResource(R.string.close)) } },
    dismissButton = {
        TextButton(onRemove) { Text(stringResource(R.string.delete)) }
        if (!first) TextButton(onFirst) { Text(stringResource(R.string.dictionary_first)) }
    },
    title = { Text(one.name) },
    text = {
        Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
            Text(size(one), color = MaterialTheme.colorScheme.onSurface)
            if (one.description.isNotBlank()) Text(one.description, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
    },
)

private val DictionaryProblem.message: Int
    @StringRes get() = when (this) {
        DictionaryProblem.UNKNOWN -> R.string.dictionary_unknown
        DictionaryProblem.INCOMPLETE -> R.string.dictionary_incomplete
        DictionaryProblem.DAMAGED -> R.string.dictionary_damaged
        DictionaryProblem.TOO_BIG -> R.string.dictionary_too_big
        DictionaryProblem.NO_SPACE -> R.string.dictionary_no_space
        DictionaryProblem.UNREADABLE -> R.string.dictionary_unreadable
    }

/** A file from the window of Android in which files are chosen. */
fun chosenFile(resolver: ContentResolver, uri: Uri): ChosenFile {
    val name = try {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
    } catch (e: RuntimeException) {
        // The file is opened next, and that tells what is wrong.
        null
    }
    return ChosenFile(name.orEmpty()) {
        try {
            resolver.openInputStream(uri)
        } catch (e: RuntimeException) {
            throw IOException("Cannot open the file", e)
        } ?: throw IOException("Cannot open the file")
    }
}
