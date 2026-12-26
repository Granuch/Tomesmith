package io.github.granuch.tomesmith.stats

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.granuch.tomesmith.R
import io.github.granuch.tomesmith.library.FinishDialog
import io.github.granuch.tomesmith.library.progress
import io.github.granuch.tomesmith.library.thickness
import io.github.granuch.tomesmith.ui.BookCover
import io.github.granuch.tomesmith.ui.MenuButton
import io.github.granuch.tomesmith.ui.ScreenHeader
import io.github.granuch.tomesmith.ui.dateOf
import java.io.File
import java.time.LocalDate

private const val FIRST_YEAR = 1950

/** Finished books of which nobody knows when, for example those from another reader. The year is enough. */
@Composable
fun UndatedScreen(
    books: List<UndatedBook>,
    coverFile: (String) -> File,
    onYear: (UndatedBook, Int) -> Unit,
    onDay: (UndatedBook, LocalDate) -> Unit,
    onLeaveOut: (UndatedBook, Boolean) -> Unit,
    onBack: () -> Unit,
    contentPadding: PaddingValues,
) {
    val thisYear = LocalDate.now().year
    /** The book for which a day or an earlier year is being chosen. */
    var dayFor by rememberSaveable { mutableStateOf<Long?>(null) }
    var yearFor by rememberSaveable { mutableStateOf<Long?>(null) }
    books.find { it.book.id == dayFor }?.let { book ->
        val close = { dayFor = null }
        FinishDialog(book.finish?.takeIf { !it.yearOnly }?.day, onSave = { close(); onDay(book, it) }, onRemove = null, onClose = close)
    }
    books.find { it.book.id == yearFor }?.let { book -> YearDialog(thisYear - RECENT, onChoose = { yearFor = null; onYear(book, it) }, onClose = { yearFor = null }) }
    Column(Modifier.fillMaxSize().padding(top = contentPadding.calculateTopPadding())) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            MenuButton(R.drawable.ic_back, R.string.back, onBack)
            ScreenHeader(stringResource(R.string.undated_title), Modifier.padding(end = 20.dp))
        }
        LazyColumn(contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = contentPadding.calculateBottomPadding() + 24.dp)) {
            item(key = "about") { Text(stringResource(R.string.undated_about), Modifier.padding(top = 4.dp, bottom = 16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            items(books, key = { it.book.id }) { book ->
                HorizontalDivider()
                Row(Modifier.fillMaxWidth().padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    BookCover(book.book.coverFile?.let(coverFile), book.book.title, book.book.authors, book.book.id, book.book.progress, book.book.thickness, Modifier.width(54.dp))
                    Column(Modifier.weight(1f).padding(start = 4.dp)) {
                        Text(book.book.title, style = MaterialTheme.typography.titleSmall)
                        book.book.authors?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                }
                val year = book.finish?.day?.year
                FlowRow(Modifier.padding(top = 12.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
                    for (option in thisYear downTo thisYear - RECENT + 1) Option(option.toString(), option == year) { onYear(book, option) }
                    val earlier = year?.takeIf { it <= thisYear - RECENT }
                    Option(earlier?.toString() ?: stringResource(R.string.undated_earlier), earlier != null) { yearFor = book.book.id }
                }
                Row(Modifier.padding(bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    val day = book.finish?.takeIf { !it.yearOnly }?.day
                    TextButton({ dayFor = book.book.id }, contentPadding = PaddingValues(0.dp)) { Text(day?.let { dateOf(it) } ?: stringResource(R.string.undated_day)) }
                    TextButton({ onLeaveOut(book, !book.leftOut) }, contentPadding = PaddingValues(0.dp)) { Text(stringResource(if (book.leftOut) R.string.undated_take_in else R.string.undated_leave_out)) }
                }
            }
        }
    }
}

/** So many years are offered at once. */
private const val RECENT = 4

@Composable
private fun Option(name: String, chosen: Boolean, onChoose: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.small
    Box(
        Modifier
            .clip(shape)
            .background(if (chosen) colors.primaryContainer else colors.background)
            .border(1.dp, if (chosen) colors.primary else colors.outlineVariant, shape)
            .selectable(chosen, role = Role.RadioButton, onClick = onChoose)
            .heightIn(min = 48.dp)
            .padding(horizontal = 13.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(name, color = if (chosen) colors.primary else colors.onSurface, fontWeight = if (chosen) FontWeight.Bold else null)
    }
}

@Composable
private fun YearDialog(last: Int, onChoose: (Int) -> Unit, onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        confirmButton = { TextButton(onClose) { Text(stringResource(R.string.cancel)) } },
        title = { Text(stringResource(R.string.undated_year), style = MaterialTheme.typography.titleLarge) },
        text = {
            LazyColumn(Modifier.heightIn(max = 380.dp)) {
                items((last downTo FIRST_YEAR).toList()) { year ->
                    Text(
                        text = year.toString(),
                        modifier = Modifier.fillMaxWidth().clickable(role = Role.Button) { onChoose(year) }.heightIn(min = 48.dp).wrapContentHeight(Alignment.CenterVertically),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        },
    )
}
