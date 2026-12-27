package io.github.granuch.tomesmith.reader

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.text.format.DateFormat
import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.granuch.tomesmith.R
import io.github.granuch.tomesmith.settings.LineItem
import io.github.granuch.tomesmith.settings.LinePlace
import io.github.granuch.tomesmith.settings.PageLines
import io.github.granuch.tomesmith.stats.Speed
import io.github.granuch.tomesmith.ui.duration
import io.github.granuch.tomesmith.ui.pages
import java.util.Date

/** The clock and the battery of the phone. */
internal class PhoneSigns {
    var time by mutableStateOf("")
    var battery by mutableStateOf<Battery?>(null)
}

@Composable
internal fun rememberPhoneSigns(): PhoneSigns {
    val context = LocalContext.current
    val signs = remember { PhoneSigns() }
    DisposableEffect(context) {
        fun readTime() {
            signs.time = DateFormat.getTimeFormat(context).format(Date())
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action != Intent.ACTION_BATTERY_CHANGED) return readTime()
                // Comes with every change, also when the phone is plugged in or unplugged.
                signs.battery = batteryOf(
                    level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1),
                    scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 0),
                    plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0),
                    status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN),
                )
            }
        }
        readTime()
        val events = IntentFilter().apply {
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
            addAction(Intent.ACTION_BATTERY_CHANGED)
        }
        context.registerReceiver(receiver, events)
        onDispose { context.unregisterReceiver(receiver) }
    }
    return signs
}

/** Everything that the lines can tell. [readToday] is null while it is not known. */
internal class LineValues(val state: ReaderState.Ready, val place: Place, val number: PageNumber?, val speed: Speed?, val readToday: Long?, val phone: PhoneSigns)

/** Null when there is nothing to say at the moment, or when the book does not know it. */
@Composable
private fun LineValues.text(item: LineItem): String? {
    val length = state.book.content.length
    val offset = place.offset
    if (item != LineItem.CLOCK && item != LineItem.BATTERY && place.page == null) return null
    return when (item) {
        LineItem.CLOCK -> phone.time
        LineItem.BATTERY -> phone.battery?.let { stringResource(R.string.battery, it.percent) }
        LineItem.BOOK_TITLE -> state.book.title
        LineItem.CHAPTER_TITLE -> state.book.content.chapters.let { it.getOrNull(chapterAt(it, offset)) }?.title
        // The pages of a PDF have an outline at best, and no chapters that could be counted.
        LineItem.CHAPTER -> if (state.segments.size < 2 || state.book.pages != null) null else stringResource(R.string.chapter_of, segmentAt(state.segments, offset) + 1, state.segments.size)
        LineItem.PAGE -> when {
            state.book.pages != null -> stringResource(R.string.page_of, offset + 1, length)
            number == null -> null
            else -> stringResource(if (number.exact) R.string.page_short else R.string.page_short_guessed, number.page, number.of)
        }
        LineItem.PAGES_LEFT_IN_CHAPTER -> if (state.segments.size < 2) null else pagesLeft(place, segmentEnd(state.segments, offset, length), length, number, state.book.pages != null)?.let {
            when {
                it.pages == 0 -> stringResource(R.string.chapter_last_page)
                it.exact -> pluralStringResource(R.plurals.pages_to_chapter_end, it.pages, it.pages)
                else -> pluralStringResource(R.plurals.pages_to_chapter_end_guessed, it.pages, it.pages)
            }
        }
        LineItem.PERCENT -> stringResource(R.string.percent, percentAt(place, length))
        LineItem.TIME_LEFT_IN_CHAPTER -> {
            val end = segmentEnd(state.segments, offset, length)
            if (speed == null || percentAt(place, length) == 100 || state.segments.size < 2 || end >= length) null else stringResource(R.string.left_in_chapter, duration(speed.timeFor(end - offset)))
        }
        LineItem.TIME_LEFT_IN_BOOK -> if (speed == null || percentAt(place, length) == 100) null else stringResource(R.string.left_in_book, duration(speed.timeFor(length - offset)))
        LineItem.READ_TODAY -> readToday?.let { stringResource(R.string.read_today, duration(it)) }
    }
}

/** What may have many words gives way when there is too little room. */
private val LineItem.isLong get() = this == LineItem.BOOK_TITLE || this == LineItem.CHAPTER_TITLE || this == LineItem.TIME_LEFT_IN_CHAPTER

/** One thing in a line. While the line is [edited], its name stands for what cannot be told at the moment. */
@Composable
private fun RowScope.LineText(values: LineValues, item: LineItem, style: TextStyle, modifier: Modifier = Modifier, edited: Boolean = false) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val text = values.text(item) ?: if (edited) stringResource(item.label) else return
    val room = if (item.isLong || edited) Modifier.weight(1f, fill = false) else Modifier
    if (item == LineItem.BATTERY && values.phone.battery?.charging == true) {
        val spoken = stringResource(R.string.battery_charging, values.phone.battery?.percent ?: 0)
        Row(modifier.then(room), verticalAlignment = Alignment.CenterVertically) {
            // With large letters the words give way, not the sign.
            Text(text, Modifier.weight(1f, fill = false).semantics { contentDescription = spoken }, color = muted, maxLines = 1, style = style)
            // As high as the line, so that it grows with the letters.
            Icon(painterResource(R.drawable.ic_charging), null, Modifier.size(with(LocalDensity.current) { style.lineHeight.toDp() }), muted)
        }
        return
    }
    val spoken = if (item == LineItem.PAGE && values.number != null && !edited) stringResource(R.string.page_of, values.number.page, values.number.of) else null
    val strong = item == LineItem.PERCENT && style == MaterialTheme.typography.labelMedium
    Text(
        text = text,
        modifier = modifier.then(room).then(if (spoken != null) Modifier.semantics { contentDescription = spoken } else Modifier),
        color = if (strong) MaterialTheme.colorScheme.onSurface else muted,
        fontWeight = if (strong) FontWeight.Bold else null,
        overflow = TextOverflow.Ellipsis,
        maxLines = 1,
        style = style,
    )
}

@Composable
private fun Ribbon() = Icon(painterResource(R.drawable.ic_bookmark_set), stringResource(R.string.bookmark_here), Modifier.size(18.dp), MaterialTheme.colorScheme.primary)

/** The line at the top, on both sides of a camera that may be in the middle. A small ribbon stands for a bookmark. */
@Composable
internal fun TopLine(lines: PageLines, values: LineValues, bookmarked: Boolean) {
    val camera = WindowInsets.displayCutout.asPaddingValues().calculateTopPadding()
    Row(
        // An empty line leaves its room to the text, but no text hides behind the camera.
        modifier = Modifier.fillMaxWidth().heightIn(min = if (lines.hasTop) 40.dp else maxOf(camera, 20.dp)).padding(horizontal = 24.dp),
        // The room for the camera.
        horizontalArrangement = Arrangement.spacedBy(32.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val style = MaterialTheme.typography.labelSmall
        Row(Modifier.weight(1f), Arrangement.spacedBy(10.dp)) {
            for (item in lines.at(LinePlace.TOP_LEFT)) LineText(values, item, style)
        }
        Row(Modifier.weight(1f), Arrangement.spacedBy(10.dp, Alignment.End), Alignment.CenterVertically) {
            if (bookmarked) Ribbon()
            for (item in lines.at(LinePlace.TOP_RIGHT)) LineText(values, item, style)
        }
    }
}

/** The bar of chapters and the line below the page. Right after a jump it also offers the way back. */
@Composable
internal fun BottomLine(lines: PageLines, values: LineValues, rightToLeft: Boolean, onJumpBack: () -> Unit) {
    val place = values.place
    val length = values.state.book.content.length
    val style = MaterialTheme.typography.labelMedium
    val jumped = place.returnTo != null && place.justJumped
    Box {
        Column(Modifier.fillMaxWidth().padding(start = 20.dp, top = 8.dp, end = 20.dp, bottom = 14.dp)) {
            if (lines.chapterBar) ChapterBar(values.state, if (place.page == null) 0 else if (percentAt(place, length) == 100) length else place.offset, rightToLeft)
            if (lines.chapterBar && lines.hasBottom) Spacer(Modifier.height(6.dp))
            // The height stays when there is nothing to say, or the pages would be counted again.
            if (lines.hasBottom) Row(Modifier.fillMaxWidth().heightIn(min = lineHeight(style)), horizontalArrangement = Arrangement.SpaceBetween) {
                Group(lines.at(LinePlace.BOTTOM_LEFT), values, style)
                // The way back after a jump needs this place.
                val middle = lines.at(LinePlace.BOTTOM_MIDDLE)
                if (!jumped) for (item in middle) LineText(values, item, style, Modifier.padding(start = 8.dp, end = if (item == middle.last()) 8.dp else 0.dp))
                Group(lines.at(LinePlace.BOTTOM_RIGHT), values, style)
            }
        }
        if (jumped && place.returnTo != null) {
            Text(
                text = stringResource(R.string.back_to_percent, percentOf(place.returnTo, length)),
                modifier = (if (lines.hasBottom) Modifier.align(Alignment.BottomCenter) else lifted(0.dp))
                    .then(if (lines.hasBottom) Modifier else Modifier.background(MaterialTheme.colorScheme.background))
                    .clickable(onClick = onJumpBack, role = Role.Button)
                    // The place to tap reaches above the words, which stay on the line of the others.
                    .padding(start = 24.dp, top = 16.dp, end = 24.dp, bottom = 14.dp),
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                style = style,
            )
        }
    }
}

/**
 * For what takes the place of the bottom line. When that is empty, it reaches over the page: a page that gets another
 * height would be laid out again.
 */
internal fun BoxScope.lifted(height: Dp): Modifier = Modifier.matchParentSize().wrapContentHeight(Alignment.Bottom, unbounded = true).then(if (height > 0.dp) Modifier.height(height) else Modifier)

@Composable
private fun lineHeight(style: TextStyle): Dp = with(LocalDensity.current) { style.lineHeight.toDp() }

/** What stands together at one end of the bottom line. It keeps its end also when it is empty. */
@Composable
private fun RowScope.Group(items: List<LineItem>, values: LineValues, style: TextStyle) {
    Row(if (items.any { it.isLong }) Modifier.weight(1f, fill = false) else Modifier, Arrangement.spacedBy(10.dp)) {
        for (item in items) LineText(values, item, style)
    }
}

/** The places of a line side by side, to be chosen with a tap. Two things stand below each other, because on the page they have more room. */
@Composable
internal fun EditedLine(places: List<LinePlace>, chosen: LinePlace, lines: PageLines, values: LineValues, onChoose: (LinePlace) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(horizontal = 14.dp), Arrangement.spacedBy(8.dp)) {
        for (place in places) {
            val name = stringResource(place.label)
            Column(
                modifier = Modifier.weight(if (place == LinePlace.BOTTOM_MIDDLE) 1.5f else 1f).fillMaxHeight()
                    .border(if (place == chosen) 2.dp else 1.dp, if (place == chosen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline, MaterialTheme.shapes.extraSmall)
                    .clickable(onClickLabel = name, role = Role.Button) { onChoose(place) }
                    .semantics { contentDescription = name }
                    .heightIn(min = 48.dp).padding(horizontal = 8.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = when (place) {
                    LinePlace.TOP_LEFT, LinePlace.BOTTOM_LEFT -> Alignment.Start
                    LinePlace.BOTTOM_MIDDLE -> Alignment.CenterHorizontally
                    LinePlace.TOP_RIGHT, LinePlace.BOTTOM_RIGHT -> Alignment.End
                },
            ) {
                for (item in lines.at(place)) Row { LineText(values, item, if (place.isTop) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelMedium, edited = true) }
            }
        }
    }
}

/** Divided into chapters, so it shows both the place in the book and in the chapter. It fills up to the side where the next page is. */
@Composable
internal fun ChapterBar(state: ReaderState.Ready, offset: Int, rightToLeft: Boolean, modifier: Modifier = Modifier) {
    val length = state.book.content.length
    val read = MaterialTheme.colorScheme.primary
    val unread = MaterialTheme.colorScheme.pages
    Canvas(modifier.fillMaxWidth().height(6.dp)) {
        val gap = if (state.segments.size > 30) 1.dp.toPx() else 2.dp.toPx()
        val shown = size.width * offset / length
        state.segments.forEachIndexed { i, start ->
            val left = size.width * start / length
            val right = if (i == state.segments.lastIndex) size.width else size.width * state.segments[i + 1] / length - gap
            if (right <= left) return@forEachIndexed
            fun draw(color: Color, to: Float) = drawRect(color, Offset(if (rightToLeft) size.width - to else left, 0f), Size(to - left, size.height))
            draw(unread, right)
            if (shown > left) draw(read, minOf(shown, right))
        }
    }
}

@get:StringRes
internal val LineItem.label: Int
    get() = when (this) {
        LineItem.CLOCK -> R.string.line_clock
        LineItem.BATTERY -> R.string.line_battery
        LineItem.BOOK_TITLE -> R.string.line_book_title
        LineItem.CHAPTER_TITLE -> R.string.line_chapter_title
        LineItem.CHAPTER -> R.string.line_chapter
        LineItem.PAGE -> R.string.line_page
        LineItem.PAGES_LEFT_IN_CHAPTER -> R.string.line_pages_left
        LineItem.PERCENT -> R.string.line_percent
        LineItem.TIME_LEFT_IN_CHAPTER -> R.string.line_time_chapter
        LineItem.TIME_LEFT_IN_BOOK -> R.string.line_time_book
        LineItem.READ_TODAY -> R.string.line_read_today
    }

@get:StringRes
internal val LinePlace.label: Int
    get() = when (this) {
        LinePlace.TOP_LEFT -> R.string.lines_top_left
        LinePlace.TOP_RIGHT -> R.string.lines_top_right
        LinePlace.BOTTOM_LEFT -> R.string.lines_bottom_left
        LinePlace.BOTTOM_MIDDLE -> R.string.lines_bottom_middle
        LinePlace.BOTTOM_RIGHT -> R.string.lines_bottom_right
    }
