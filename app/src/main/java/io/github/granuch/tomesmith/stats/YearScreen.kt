package io.github.granuch.tomesmith.stats

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.granuch.tomesmith.R
import io.github.granuch.tomesmith.data.BEST_RATING
import io.github.granuch.tomesmith.ui.BookCover
import io.github.granuch.tomesmith.ui.InterfaceFont
import io.github.granuch.tomesmith.ui.MenuButton
import io.github.granuch.tomesmith.ui.ScreenHeader
import io.github.granuch.tomesmith.ui.bookColors
import io.github.granuch.tomesmith.ui.dateOf
import io.github.granuch.tomesmith.ui.duration
import io.github.granuch.tomesmith.ui.pages
import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle as NameStyle
import java.util.Locale

/** A year of reading: its finished books, and what there is to remember. A few books are shown by their covers, many of them on shelves, which would be half empty with a few. */
@Composable
fun YearScreen(year: YearInBooks, coverFile: (String) -> File, onBook: (Long) -> Unit, onBack: () -> Unit, contentPadding: PaddingValues) {
    val locale = Locale.forLanguageTag(stringResource(R.string.language))
    Column(Modifier.fillMaxSize().padding(top = contentPadding.calculateTopPadding())) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            MenuButton(R.drawable.ic_back, R.string.back, onBack)
            ScreenHeader(stringResource(R.string.year_title, year.year.toString()))
        }
        LazyColumn(contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = contentPadding.calculateBottomPadding() + 24.dp)) {
            item(key = "totals") {
                Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (year.books.isNotEmpty()) Total(year.books.size.toString(), pluralStringResource(R.plurals.year_finished, year.books.size), Modifier.weight(1f))
                    if (year.readMs > 0) {
                        Total(duration(year.readMs), stringResource(R.string.time_read), Modifier.weight(1f))
                        Total(year.readingDays.toString(), pluralStringResource(R.plurals.days_with_book, year.readingDays), Modifier.weight(1f))
                    }
                }
                year.since?.let { Hint(stringResource(R.string.year_since, dateOf(it))) }
            }
            val few = year.books.size <= FEW_BOOKS
            if (few && year.books.isNotEmpty()) {
                item(key = "covers") {
                    if (year.books.size == 1) OneBook(year.books.single(), coverFile, locale, onBook) else Covers(year.books, coverFile, locale, onBook)
                    if (year.books.size > 1 && year.best.isNotEmpty()) Hint(stringResource(R.string.year_shelf_ratings))
                }
            }
            if (!few) {
                item(key = "shelves") {
                    Bookcase(year.books, bookColors(year.books.map { it.book }, coverFile), locale, onBook)
                    if (year.books.any { it.readMs > 0 }) Hint(stringResource(R.string.year_shelf_about))
                    if (year.best.isNotEmpty()) Hint(stringResource(R.string.year_shelf_ratings))
                }
            }
            item(key = "short") { InShort(year, locale) }
            if (!few) {
                item(key = "finished") { Heading(stringResource(R.string.finished_books), year.books.size.toString()) }
                itemsIndexed(year.books) { _, book -> BookLine(book, locale) { onBook(book.book.id) } }
            }
        }
    }
}

@Composable
private fun Hint(text: String) = Text(text, Modifier.padding(top = 10.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)

/** Up to here the covers of the books say more than their backs. */
private const val FEW_BOOKS = 12

@Composable
private fun YearBook.spoken(): String = rating?.let { stringResource(R.string.title_and_value, book.title, stringResource(R.string.rating_value, it, BEST_RATING)) } ?: book.title

private fun YearBook.day(locale: Locale): String? = if (yearOnly) null else DateTimeFormatter.ofPattern("d MMM", locale).format(date)

@Composable
private fun YearCover(item: YearBook, coverFile: (String) -> File, modifier: Modifier = Modifier) =
    BookCover(item.book.coverFile?.let(coverFile), item.book.title, item.book.authors, item.book.id, progress = 0f, length = item.book.length, modifier = modifier)

/** The covers side by side in the order of the year, each with its day and the user's rating. */
@Composable
private fun Covers(books: List<YearBook>, coverFile: (String) -> File, locale: Locale, onBook: (Long) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 20.dp)) {
        val columns = (maxWidth / 130.dp).toInt().coerceAtLeast(3)
        Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
            for (row in books.chunked(columns)) {
                Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    for (item in row) {
                        val spoken = item.spoken()
                        val open = { onBook(item.book.id) }
                        Column(
                            Modifier.weight(1f).clickable(onClick = open).clearAndSetSemantics {
                                contentDescription = spoken
                                role = Role.Button
                                onClick { open(); true }
                            },
                        ) {
                            YearCover(item, coverFile)
                            // As wide as the cover itself, without the edge of its pages.
                            Row(Modifier.fillMaxWidth().padding(top = 6.dp, end = 14.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(item.day(locale).orEmpty(), Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                                item.rating?.let { Text(it.toString(), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodySmall) }
                            }
                        }
                    }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

/** The only book of the year gets a large cover, with what is known about it beside it. */
@Composable
private fun OneBook(item: YearBook, coverFile: (String) -> File, locale: Locale, onBook: (Long) -> Unit) {
    val facts = listOfNotNull(
        item.day(locale)?.let { stringResource(R.string.finished) to it },
        if (item.readMs > 0) stringResource(R.string.year_time) to duration(item.readMs) else null,
        item.rating?.let { stringResource(R.string.year_rating) to stringResource(R.string.rating_value, it, BEST_RATING) },
    )
    val title = item.book.title
    Row(Modifier.fillMaxWidth().padding(top = 20.dp).clickable(role = Role.Button) { onBook(item.book.id) }.semantics { contentDescription = title }, Arrangement.spacedBy(14.dp)) {
        YearCover(item, coverFile, Modifier.width(182.dp))
        Column(Modifier.weight(1f), Arrangement.spacedBy(10.dp)) {
            for ((name, value) in facts) {
                Column {
                    Text(name, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                    Text(value, style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
}

@Composable
private fun Bookcase(books: List<YearBook>, colors: Map<Long, Color>, locale: Locale, onBook: (Long) -> Unit) {
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val shelves = remember(books, maxWidth) { shelve(books.map { it.readMs }, maxWidth.value) }
        Column {
            var from = 0
            for (row in shelves.rows) {
                val here = books.subList(from, from + row.size)
                from += row.size
                Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(SPINE_GAP.dp)) {
                    here.forEachIndexed { i, book -> Spine(book, row[i].dp, shelves.height.dp, colors[book.book.id] ?: MaterialTheme.colorScheme.primary, measurer) { onBook(book.book.id) } }
                }
                Spacer(Modifier.fillMaxWidth().height(6.dp).background(MaterialTheme.colorScheme.pages))
                Text(monthsOf(here, locale), Modifier.padding(top = 3.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

/** For example "January to March". */
@Composable
private fun monthsOf(books: List<YearBook>, locale: Locale): String {
    val dates = books.filter { !it.yearOnly }.map { it.date }
    if (dates.isEmpty()) return stringResource(R.string.year_no_day)
    fun name(date: LocalDate) = date.month.getDisplayName(NameStyle.FULL_STANDALONE, locale)
    return if (dates.first().month == dates.last().month) name(dates.first()) else stringResource(R.string.year_months, name(dates.first()), name(dates.last()))
}

private val DarkInk = Color(0xFF1D222B)

/** The title along the back of the book, and the rating at its foot. The letters do not grow with the font of the phone, because the book does not either: the list below has the whole title. */
@Composable
private fun Spine(item: YearBook, width: Dp, height: Dp, color: Color, measurer: TextMeasurer, onClick: () -> Unit) {
    val spoken = item.spoken()
    // Whichever is easier to read.
    val ink = if (color.luminance() > 0.21f) DarkInk else Color.White
    Spacer(
        Modifier
            .size(width, height)
            .clip(RoundedCornerShape(topStart = 2.dp, topEnd = 2.dp))
            .background(color)
            .clickable(onClick = onClick)
            .clearAndSetSemantics {
                contentDescription = spoken
                role = Role.Button
                onClick { onClick(); true }
            }
            .drawWithCache {
                val style = TextStyle(ink, (if (width > 28.dp) 15.dp else 13.dp).toSp(), FontWeight.Bold, fontFamily = InterfaceFont)
                val rating = item.rating?.let { measurer.measure(it.toString(), style.copy(fontSize = 13.dp.toSp()), maxLines = 1, softWrap = false, density = this) }
                val margin = 8.dp.toPx()
                val foot = if (rating == null) margin else rating.size.height + margin
                val title = measurer.measure(item.book.title, style, TextOverflow.Ellipsis, maxLines = 1, constraints = Constraints(maxWidth = (size.height - margin - foot).toInt().coerceAtLeast(1)), density = this)
                onDrawBehind {
                    // The upper left corner of the words becomes the upper right one.
                    val corner = Offset((size.width + title.size.height) / 2, margin)
                    rotate(90f, corner) { drawText(title, topLeft = corner) }
                    if (rating != null) drawText(rating, topLeft = Offset((size.width - rating.size.width) / 2, size.height - rating.size.height - margin / 2))
                }
            },
    )
}

@Composable
private fun InShort(year: YearInBooks, locale: Locale) {
    val month = year.month
    val facts = listOfNotNull(
        year.most?.let { stringResource(R.string.year_most) to stringResource(R.string.title_and_value, it.book.title, duration(it.readMs)) },
        year.longest?.let { stringResource(R.string.year_longest) to stringResource(R.string.title_and_value, it.book.title, duration(it.readMs)) },
        month?.let { stringResource(R.string.year_month) to stringResource(R.string.title_and_value, it.getDisplayName(NameStyle.FULL_STANDALONE, locale), duration(year.monthMs)) },
        year.hour?.let { stringResource(R.string.year_hour) to stringResource(R.string.year_hours, "$it:00", "${(it + 1) % 24}:00") },
        year.best.firstOrNull()?.rating?.let { rating -> stringResource(R.string.year_best, rating) to year.best.joinToString(", ") { it.book.title } },
        if (year.quotes > 0) stringResource(R.string.quotes) to year.quotes.toString() else null,
    )
    if (facts.isEmpty()) return
    Column {
        Heading(stringResource(R.string.year_short))
        for ((name, value) in facts) {
            HorizontalDivider()
            Row(Modifier.fillMaxWidth().padding(vertical = 9.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(name, Modifier.weight(2f).alignByBaseline(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(value, Modifier.weight(3f).alignByBaseline(), fontWeight = FontWeight.SemiBold, textAlign = TextAlign.End)
            }
        }
    }
}

@Composable
private fun BookLine(item: YearBook, locale: Locale, onClick: () -> Unit) {
    Column(Modifier.clickable(onClick = onClick)) {
        HorizontalDivider()
        Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(64.dp)) {
                item.day(locale)?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            Text(item.book.title, Modifier.weight(1f))
            item.rating?.let { Text(it.toString(), Modifier.padding(start = 12.dp), fontWeight = FontWeight.SemiBold) }
        }
    }
}
