package io.github.granuch.tomesmith.translation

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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.granuch.tomesmith.R
import io.github.granuch.tomesmith.ui.MenuButton
import io.github.granuch.tomesmith.ui.ScreenHeader
import io.github.granuch.tomesmith.ui.SectionTitle
import java.util.Locale

/** The pairs of languages on the phone, the one that is being downloaded, and those that can be downloaded. */
@Composable
fun TranslationScreen(
    catalog: TranslationCatalog,
    installed: List<InstalledPair>,
    engineReady: Boolean,
    fetching: Fetching,
    onDownload: (LanguagePair) -> Unit,
    onCancel: () -> Unit,
    onRemove: (String) -> Unit,
    onCloseProblem: () -> Unit,
    onBack: () -> Unit,
    contentPadding: PaddingValues,
) {
    val interfaceLanguage = Locale.forLanguageTag(stringResource(R.string.language))
    fun name(language: String) = Locale.forLanguageTag(language).getDisplayName(interfaceLanguage).ifEmpty { language }
    fun name(from: String, to: String) = "${name(from)} \u2192 ${name(to)}"
    var removing by rememberSaveable { mutableStateOf<String?>(null) }
    var asking by rememberSaveable { mutableStateOf<String?>(null) }
    installed.find { it.id == removing }?.let { pair ->
        AlertDialog(
            onDismissRequest = { removing = null },
            confirmButton = { TextButton({ removing = null; onRemove(pair.id) }) { Text(stringResource(R.string.delete)) } },
            dismissButton = { TextButton({ removing = null }) { Text(stringResource(R.string.cancel)) } },
            title = { Text(name(pair.from, pair.to)) },
            text = { Text(stringResource(R.string.translation_delete, megabytes(pair.bytes)), color = MaterialTheme.colorScheme.onSurface) },
        )
    }
    catalog.pairs.find { it.id == asking }?.let { pair ->
        val bytes = pair.bytes + if (engineReady) 0 else catalog.engine.size
        AlertDialog(
            onDismissRequest = { asking = null },
            confirmButton = { TextButton({ asking = null; onDownload(pair) }) { Text(stringResource(R.string.translation_download)) } },
            dismissButton = { TextButton({ asking = null }) { Text(stringResource(R.string.cancel)) } },
            title = { Text(name(pair.from, pair.to)) },
            text = { Text(stringResource(R.string.translation_download_text, megabytes(bytes)), color = MaterialTheme.colorScheme.onSurface) },
        )
    }
    if (fetching is Fetching.Failed) {
        AlertDialog(
            onDismissRequest = onCloseProblem,
            confirmButton = { TextButton(onCloseProblem) { Text(stringResource(R.string.close)) } },
            title = { Text(stringResource(R.string.translation_not_downloaded)) },
            text = { Text(stringResource(fetching.problem.message), color = MaterialTheme.colorScheme.onSurface) },
        )
    }
    // The language of the phone first: that is probably the one into which the user wants to translate.
    val phone = languageOf(LocalLocale.current.platformLocale.toLanguageTag())
    val offered = remember(catalog, installed) {
        catalog.pairs.filter { pair -> installed.none { it.id == pair.id } }
            .sortedWith(compareBy({ it.to != phone }, { it.from != phone }, { name(it.from, it.to) }))
    }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val list = rememberLazyListState()
    // The progress is at the top, far from the pair that was tapped.
    val working = fetching is Fetching.Working
    LaunchedEffect(working) { if (working) list.animateScrollToItem(0) }
    Column(Modifier.fillMaxSize().padding(top = contentPadding.calculateTopPadding())) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            MenuButton(R.drawable.ic_back, R.string.back, onBack)
            ScreenHeader(stringResource(R.string.translation), Modifier.padding(end = 20.dp))
        }
        LazyColumn(state = list, contentPadding = PaddingValues(bottom = contentPadding.calculateBottomPadding() + 24.dp)) {
            item(key = "about") { Text(stringResource(R.string.translation_about), Modifier.padding(start = 20.dp, top = 4.dp, end = 20.dp, bottom = 16.dp), color = muted) }
            items(installed, key = { it.id }) { pair ->
                HorizontalDivider()
                Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { removing = pair.id }.heightIn(min = 72.dp).padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column {
                        Text(name(pair.from, pair.to), style = MaterialTheme.typography.bodyLarge)
                        Text(stringResource(R.string.translation_size, megabytes(pair.bytes)), color = muted, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            if (installed.isNotEmpty() && !engineReady) {
                item(key = "engine") {
                    HorizontalDivider()
                    Column(Modifier.padding(start = 20.dp, top = 16.dp, end = 20.dp)) {
                        Text(stringResource(R.string.translation_engine_missing), color = muted)
                        val again = catalog.pairs.find { it.id == installed.first().id }
                        if (again != null) TextButton({ onDownload(again) }, enabled = fetching !is Fetching.Working, contentPadding = PaddingValues(0.dp)) { Text(stringResource(R.string.translation_again)) }
                    }
                }
            }
            if (fetching is Fetching.Working) {
                item(key = "working") {
                    HorizontalDivider()
                    val pair = catalog.pairs.find { it.id == fetching.pair }
                    Column(Modifier.padding(horizontal = 20.dp, vertical = 16.dp), Arrangement.spacedBy(10.dp)) {
                        Text(pair?.let { name(it.from, it.to) } ?: fetching.pair, style = MaterialTheme.typography.bodyLarge)
                        LinearProgressIndicator({ if (fetching.total > 0) fetching.loaded.toFloat() / fetching.total else 0f }, Modifier.fillMaxWidth())
                        Text(stringResource(R.string.translation_downloading, megabytes(fetching.loaded), megabytes(fetching.total)), color = muted, style = MaterialTheme.typography.bodySmall)
                        TextButton(onCancel, contentPadding = PaddingValues(0.dp)) { Text(stringResource(R.string.cancel)) }
                    }
                }
            }
            item(key = "offered") {
                HorizontalDivider()
                Column(Modifier.padding(horizontal = 20.dp)) {
                    SectionTitle(stringResource(R.string.translation_add))
                    Text(stringResource(R.string.translation_from_mozilla), Modifier.padding(bottom = 8.dp), color = muted, style = MaterialTheme.typography.bodySmall)
                }
            }
            items(offered, key = { "offered-" + it.id }) { pair ->
                Row(
                    modifier = Modifier.fillMaxWidth().clickable(enabled = fetching !is Fetching.Working, role = Role.Button) { asking = pair.id }.heightIn(min = 52.dp).padding(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(name(pair.from, pair.to), Modifier.weight(1f))
                    Text(stringResource(R.string.translation_size, megabytes(pair.bytes)), color = muted, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

/** Whole megabytes, at least one. */
private fun megabytes(bytes: Long): Int = ((bytes + 512 * 1024) / (1024 * 1024)).toInt().coerceAtLeast(1)

private val FetchProblem.message: Int
    @StringRes get() = when (this) {
        FetchProblem.OFFLINE -> R.string.translation_offline
        FetchProblem.DAMAGED -> R.string.translation_damaged
        FetchProblem.NO_SPACE -> R.string.dictionary_no_space
    }
