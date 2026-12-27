package io.github.granuch.tomesmith.library

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.granuch.tomesmith.R
import io.github.granuch.tomesmith.book.BookFormat
import io.github.granuch.tomesmith.book.TextEncoding
import io.github.granuch.tomesmith.data.BookFileEntity
import io.github.granuch.tomesmith.data.BookFinishEntity
import io.github.granuch.tomesmith.data.BookStatus
import io.github.granuch.tomesmith.data.isOwn
import io.github.granuch.tomesmith.ui.CheckRow
import io.github.granuch.tomesmith.ui.MenuButton
import io.github.granuch.tomesmith.ui.RatingRow
import io.github.granuch.tomesmith.ui.SectionTitle
import io.github.granuch.tomesmith.ui.Segments
import io.github.granuch.tomesmith.ui.dateAndTime
import io.github.granuch.tomesmith.ui.dateOf
import io.github.granuch.tomesmith.ui.duration
import java.io.File
import java.time.LocalDate
import java.util.Locale

/** The page about one book. */
@Composable
fun BookScreen(
    details: BookDetails,
    coverFile: (String) -> File,
    scan: ScanState,
    onOpen: (Long) -> Unit,
    onStatus: (BookStatus) -> Unit,
    onFinish: (BookFinishEntity?, LocalDate) -> Unit,
    onRemoveFinish: (BookFinishEntity) -> Unit,
    onRate: (Int?) -> Unit,
    onReview: (String) -> Unit,
    onShelf: (Long, Boolean) -> Unit,
    onNewShelf: () -> Unit,
    onEncoding: (TextEncoding?) -> Unit,
    onFavorite: (Boolean) -> Unit,
    onCorrect: () -> Unit,
    onQuotes: () -> Unit,
    onSeries: (String) -> Unit,
    onRemove: () -> Unit,
    onBack: () -> Unit,
    contentPadding: PaddingValues,
) {
    val book = details.book
    var writing by rememberSaveable { mutableStateOf(false) }
    // Remembered while the editor is open, so that the page is at the same place afterwards.
    val scroll = rememberScrollState()
    if (writing) {
        BackHandler { writing = false }
        return ReviewEditor(book.title, details.review?.review, onSave = { writing = false; onReview(it) }, onClose = { writing = false })
    }
    Column(Modifier.fillMaxSize().padding(contentPadding)) {
        Row {
            MenuButton(R.drawable.ic_back, R.string.back_to_library, onBack)
            Spacer(Modifier.weight(1f))
            MenuButton(if (book.favorite) R.drawable.ic_star_set else R.drawable.ic_star, if (book.favorite) R.string.favorite_remove else R.string.favorite_add, { onFavorite(!book.favorite) })
            MenuButton(R.drawable.ic_edit, R.string.book_correct, onCorrect)
        }
        Column(Modifier.verticalScroll(scroll).padding(horizontal = 20.dp)) {
            Spacer(Modifier.height(4.dp))
            BookHead(book, coverFile, scan, onOpen, titleLines = Int.MAX_VALUE) {
                if (book.series != null) {
                    Text(
                        text = seriesLine(book.series, book.seriesNumber),
                        modifier = Modifier.clickable(onClickLabel = stringResource(R.string.series_open), onClick = { onSeries(book.series) }).heightIn(min = 40.dp).wrapContentHeight(Alignment.CenterVertically),
                        color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
            SectionTitle(stringResource(R.string.book_status))
            Segments(BookStatus.entries.map { stringResource(it.label) }, book.status.ordinal, { onStatus(BookStatus.entries[it]) })
            if (book.status == BookStatus.FINISHED || details.finishes.isNotEmpty()) Finishes(details.finishes, onFinish, onRemoveFinish)
            Reading(details)
            SectionTitle(stringResource(R.string.rating))
            RatingRow(details.review?.rating, onRate)
            details.review?.review?.let { Text(it, Modifier.padding(top = 10.dp), style = MaterialTheme.typography.bodyLarge) }
            TextButton({ writing = true }, contentPadding = PaddingValues(0.dp)) { Text(stringResource(if (details.review?.review == null) R.string.review_write else R.string.review_edit)) }
            Shelves(details, onShelf, onNewShelf)
            if (details.quotes > 0) {
                SectionTitle(stringResource(R.string.quotes))
                TextButton(onQuotes, contentPadding = PaddingValues(0.dp)) { Text(pluralStringResource(R.plurals.quotes_count, details.quotes, details.quotes)) }
            }
            details.annotation?.let { annotation ->
                SectionTitle(stringResource(R.string.book_annotation))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (paragraph in annotation.lines()) if (paragraph.isNotBlank()) Text(paragraph.trim(), style = MaterialTheme.typography.bodyLarge)
                }
            }
            Facts(details)
            if (book.format == BookFormat.TXT) Encoding(details.encoding, onEncoding)
            RemoveButton(details, onRemove)
            Spacer(Modifier.height(24.dp))
        }
    }
}

/** How long the book was read. Nothing is said about a book that was read somewhere else. */
@Composable
private fun Reading(details: BookDetails) {
    val reading = details.reading ?: return
    Text(pluralStringResource(if (reading.whole) R.plurals.reading_days else R.plurals.reading_days_here, reading.days, duration(reading.readMs), reading.days), Modifier.padding(top = 10.dp))
    details.leftMs?.takeIf { it > 0 }?.let { Text(stringResource(R.string.left_in_book, duration(it)), color = MaterialTheme.colorScheme.onSurfaceVariant) }
}

/** The days on which the book was finished. A tap changes one of them. */
@Composable
private fun Finishes(finishes: List<BookFinishEntity>, onSave: (BookFinishEntity?, LocalDate) -> Unit, onRemove: (BookFinishEntity) -> Unit) {
    // The id of the day that is being changed, or 0 for a new one.
    var changing by rememberSaveable { mutableStateOf<Long?>(null) }
    Column(Modifier.padding(top = 6.dp)) {
        for (finish in finishes) {
            TextButton({ changing = finish.id }, contentPadding = PaddingValues(0.dp)) { Text(if (finish.yearOnly) stringResource(R.string.finish_in, finish.day.year.toString()) else stringResource(R.string.finish_on, dateOf(finish.day))) }
        }
        TextButton({ changing = 0 }, contentPadding = PaddingValues(0.dp)) {
            Text(stringResource(if (finishes.isEmpty()) R.string.finish_add else R.string.finish_another))
        }
    }
    val id = changing ?: return
    val close = { changing = null }
    val old = finishes.find { it.id == id }
    FinishDialog(old?.takeIf { !it.yearOnly }?.day, onSave = { close(); onSave(old, it) }, onRemove = old?.let { { close(); onRemove(it) } }, onClose = close)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FinishDialog(day: LocalDate?, onSave: (LocalDate) -> Unit, onRemove: (() -> Unit)?, onClose: () -> Unit) {
    // The picker counts days in UTC, whatever the zone of the phone is.
    val today = LocalDate.now()
    val past = remember(today) {
        object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis / DAY_MS <= today.toEpochDay()
            override fun isSelectableYear(year: Int) = year <= today.year
        }
    }
    val state = rememberDatePickerState((day ?: today).toEpochDay() * DAY_MS, yearRange = 1950..today.year, selectableDates = past)
    DatePickerDialog(
        onDismissRequest = onClose,
        confirmButton = {
            val chosen = state.selectedDateMillis
            TextButton({ chosen?.let { onSave(LocalDate.ofEpochDay(it / DAY_MS)) } }, enabled = chosen != null) { Text(stringResource(R.string.save)) }
        },
        dismissButton = {
            Row {
                if (onRemove != null) TextButton(onRemove) { Text(stringResource(R.string.remove)) }
                TextButton(onClose) { Text(stringResource(R.string.cancel)) }
            }
        },
    ) {
        DatePicker(state, title = { Text(stringResource(R.string.finish_title), Modifier.padding(start = 24.dp, top = 16.dp)) }, showModeToggle = false)
    }
}

private const val DAY_MS = 86_400_000L

@Composable
private fun Shelves(details: BookDetails, onShelf: (Long, Boolean) -> Unit, onNewShelf: () -> Unit) {
    SectionTitle(stringResource(R.string.group_shelves))
    for (shelf in details.shelves) {
        val on = details.book.isOn(shelf.id)
        CheckRow(on, { onShelf(shelf.id, it) }) { Text(shelf.name) }
    }
    TextButton(onNewShelf, contentPadding = PaddingValues(0.dp)) { Text(stringResource(R.string.shelf_new)) }
}

@Composable
private fun Facts(details: BookDetails) {
    val genreLines = stringArrayResource(R.array.genres)
    val genres = remember(genreLines, details.book) { GenreNames(genreLines.asList()).of(details.book) }
    SectionTitle(stringResource(R.string.book_facts))
    if (genres.isNotEmpty()) Fact(stringResource(R.string.fact_genres), genres.joinToString(", "))
    details.stored.language?.let { code ->
        val interfaceLanguage = Locale.forLanguageTag(stringResource(R.string.language))
        // For an unknown code Android returns the code itself, or nothing.
        Fact(stringResource(R.string.fact_language), Locale.forLanguageTag(code.replace('_', '-')).getDisplayLanguage(interfaceLanguage).ifEmpty { code })
    }
    Fact(stringResource(R.string.fact_added), dateAndTime(details.book.addedAt))
    for (file in details.files) {
        Fact(stringResource(R.string.fact_file), place(file), size(file, details.book.format.name))
    }
}

@Composable
private fun place(file: BookFileEntity): String = if (file.isOwn) stringResource(R.string.file_own) else if (file.path.isEmpty()) file.name else "${file.path}/${file.name}"

@Composable
private fun size(file: BookFileEntity, format: String): String =
    if (file.size >= 1_000_000) stringResource(R.string.file_mb, format, file.size / 1_000_000.0) else stringResource(R.string.file_kb, format, (file.size + 999) / 1_000)

@Composable
private fun Fact(name: String, value: String, note: String? = null) {
    Row(Modifier.padding(vertical = 5.dp)) {
        // As wide as the longest name, also with a large font.
        Text(name, Modifier.width(with(LocalDensity.current) { LocalTextStyle.current.fontSize.toDp() * 5.8f }).alignByBaseline(), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Column(Modifier.weight(1f).alignByBaseline()) {
            Text(value)
            if (note != null) Text(note, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** For a text that shows strange letters. */
@Composable
private fun Encoding(current: TextEncoding?, onChoose: (TextEncoding?) -> Unit) {
    var choosing by rememberSaveable { mutableStateOf(false) }
    Spacer(Modifier.height(12.dp))
    TextButton({ choosing = true }, contentPadding = PaddingValues(0.dp)) { Text(stringResource(R.string.encoding, stringResource(current.label))) }
    if (!choosing) return
    AlertDialog(
        onDismissRequest = { choosing = false },
        confirmButton = { TextButton({ choosing = false }) { Text(stringResource(R.string.close)) } },
        title = { Text(stringResource(R.string.encoding_title), style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()).selectableGroup()) {
                Text(stringResource(R.string.encoding_about), Modifier.padding(bottom = 8.dp))
                for (encoding in listOf(null) + TextEncoding.entries) {
                    Row(
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(encoding == current, role = Role.RadioButton, onClick = { onChoose(encoding); choosing = false }),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(encoding == current, onClick = null)
                        Text(stringResource(encoding.label), color = MaterialTheme.colorScheme.onSurface)
                    }
                }
            }
        },
    )
}

private val TextEncoding?.label: Int
    get() = when (this) {
        null -> R.string.encoding_auto
        TextEncoding.UTF_8 -> R.string.encoding_utf8
        TextEncoding.UTF_16LE -> R.string.encoding_utf16le
        TextEncoding.UTF_16BE -> R.string.encoding_utf16be
        TextEncoding.WINDOWS_1251 -> R.string.encoding_1251
        TextEncoding.KOI8 -> R.string.encoding_koi8
        TextEncoding.DOS -> R.string.encoding_dos
        TextEncoding.WINDOWS_1252 -> R.string.encoding_1252
    }

/** Names every file that goes, because the user cannot get them back here. */
@Composable
private fun RemoveButton(details: BookDetails, onRemove: () -> Unit) {
    var asking by rememberSaveable { mutableStateOf(false) }
    Spacer(Modifier.height(12.dp))
    TextButton({ asking = true }, contentPadding = PaddingValues(0.dp)) { Text(stringResource(R.string.delete_book)) }
    if (asking) {
        AlertDialog(
            onDismissRequest = { asking = false },
            confirmButton = { TextButton({ asking = false; onRemove() }) { Text(stringResource(R.string.delete)) } },
            dismissButton = { TextButton({ asking = false }) { Text(stringResource(R.string.cancel)) } },
            title = { Text(stringResource(R.string.delete_title, details.book.title), style = MaterialTheme.typography.titleLarge) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (file in details.files) if (!file.isOwn) Text(place(file), color = MaterialTheme.colorScheme.onSurface)
                    Text(stringResource(if (details.files.all { it.isOwn }) R.string.remove_text else R.string.delete_text))
                }
            },
        )
    }
}

/** Shown when the book could not be deleted. */
@Composable
fun RemovalDialog(problem: RemovalProblem?, onChooseFolder: () -> Unit, onClose: () -> Unit) {
    if (problem == null) return
    val close: @Composable () -> Unit = { TextButton(onClose) { Text(stringResource(if (problem == RemovalProblem.FAILED) R.string.close else R.string.cancel)) } }
    val text = when (problem) {
        RemovalProblem.PERMISSION -> R.string.delete_permission
        RemovalProblem.OTHER_FOLDER -> R.string.delete_other_folder
        RemovalProblem.FAILED -> R.string.delete_failed
    }
    AlertDialog(
        onDismissRequest = onClose,
        confirmButton = if (problem == RemovalProblem.FAILED) close else ({ TextButton(onChooseFolder) { Text(stringResource(R.string.choose_folder)) } }),
        dismissButton = if (problem == RemovalProblem.FAILED) null else close,
        text = { Text(stringResource(text)) },
    )
}
