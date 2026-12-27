package io.github.granuch.tomesmith.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.granuch.tomesmith.R
import io.github.granuch.tomesmith.settings.LineItem
import io.github.granuch.tomesmith.settings.LinePlace
import io.github.granuch.tomesmith.settings.PageLines
import io.github.granuch.tomesmith.ui.CheckRow
import io.github.granuch.tomesmith.ui.MenuButton
import io.github.granuch.tomesmith.ui.SwitchRow
import io.github.granuch.tomesmith.ui.isLow

/**
 * Changes the lines over the page. It lies above everything and leaves the page as it is, because a page with another
 * height would be laid out and counted again after every tap.
 */
@Composable
internal fun LinesEditor(lines: PageLines, values: LineValues, rightToLeft: Boolean, onChange: ((PageLines) -> PageLines) -> Unit, onClose: () -> Unit) {
    var place by rememberSaveable { mutableStateOf(LinePlace.BOTTOM_MIDDLE) }
    val low = isLow()
    val hint: @Composable () -> Unit = { Text(stringResource(R.string.lines_hint), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        EditedLine(
            LinePlace.entries.filter { it.isTop }, place, lines, values, { place = it },
            Modifier.background(MaterialTheme.colorScheme.background).windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top)).padding(vertical = 6.dp),
        )
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(maxHeight * if (low) 0.72f else 0.6f).background(MaterialTheme.colorScheme.background)) {
            Column(Modifier.clickable(interactionSource = null, indication = null, onClick = {}).windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)).padding(vertical = 10.dp)) {
                if (lines.chapterBar) Box(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 8.dp)) { ChapterBar(values.state, values.place.offset, rightToLeft) }
                EditedLine(LinePlace.entries.filter { !it.isTop }, place, lines, values, { place = it })
            }
            HorizontalDivider()
            Column(Modifier.weight(1f).fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer).clickable(interactionSource = null, indication = null, onClick = {})) {
                Row(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)).padding(start = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(vertical = if (low) 0.dp else 10.dp)) {
                        Text(stringResource(place.label), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                        if (!low) hint()
                    }
                    MenuButton(R.drawable.ic_close, R.string.close, onClose)
                }
                HorizontalDivider()
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)).padding(horizontal = 20.dp)) {
                    // Sideways there is little room below each other, but a lot of it beside.
                    for (row in LineItem.entries.chunked(if (low) 2 else 1)) Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                        for (item in row) Box(Modifier.weight(1f)) { CheckRow(item in lines.at(place), { onChange { it.toggled(place, item) } }) { Text(stringResource(item.label)) } }
                        if (low && row.size == 1) Spacer(Modifier.weight(1f))
                    }
                    if (low) hint()
                    HorizontalDivider(Modifier.padding(vertical = 4.dp))
                    SwitchRow(stringResource(R.string.lines_bar), lines.chapterBar, { on -> onChange { it.copy(chapterBar = on) } })
                    TextButton({ onChange { PageLines() } }, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.lines_reset)) }
                }
            }
        }
    }
}
