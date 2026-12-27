package io.github.granuch.tomesmith.reader

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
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
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.granuch.tomesmith.R
import io.github.granuch.tomesmith.settings.TapAction
import io.github.granuch.tomesmith.settings.TapLayout
import io.github.granuch.tomesmith.settings.TapZones
import io.github.granuch.tomesmith.ui.MenuButton
import io.github.granuch.tomesmith.ui.ScreenHeader

/** Ready ways to divide the page, and the own one. The parts of that are changed over the page itself. */
@Composable
internal fun ZonesEditor(zones: TapZones, mirrored: Boolean, onChange: ((TapZones) -> TapZones) -> Unit, onClose: () -> Unit) {
    var changing by rememberSaveable { mutableStateOf(false) }
    if (changing) {
        BackHandler { changing = false }
        return OwnZones(zones, mirrored, onChange, onClose)
    }
    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            // Nothing here may reach the page underneath.
            .clickable(interactionSource = null, indication = null, onClick = {})
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            MenuButton(R.drawable.ic_back, R.string.back, onClose)
            ScreenHeader(stringResource(R.string.zones), Modifier.padding(end = 20.dp))
        }
        val muted = MaterialTheme.colorScheme.onSurfaceVariant
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Text(stringResource(if (mirrored) R.string.zones_about_manga else R.string.zones_about), Modifier.padding(start = 20.dp, end = 20.dp, bottom = 14.dp), color = muted)
            Column(Modifier.selectableGroup()) {
                for (layout in TapLayout.entries) {
                    val chosen = layout == zones.layout
                    HorizontalDivider()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(if (chosen) MaterialTheme.colorScheme.surfaceContainer else MaterialTheme.colorScheme.background)
                            .selectable(chosen, role = Role.RadioButton) {
                                onChange { it.copy(layout = layout) }
                                if (layout == TapLayout.OWN) changing = true
                            }
                            .padding(horizontal = 20.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SmallPage(zones.actionsOf(layout), mirrored)
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(layout.label), fontWeight = if (chosen) FontWeight.Bold else null, style = MaterialTheme.typography.bodyLarge)
                            Text(stringResource(layout.about), color = muted, style = MaterialTheme.typography.bodySmall)
                            if (layout == TapLayout.OWN && chosen) Text(stringResource(R.string.zones_change), Modifier.padding(top = 4.dp), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
            HorizontalDivider()
            Text(stringResource(R.string.zones_first), Modifier.padding(horizontal = 20.dp, vertical = 14.dp), color = muted, style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** The part that is at this place of the screen: in a manga left and right have changed places. */
private fun partAt(row: Int, column: Int, mirrored: Boolean) = row * 3 + if (mirrored) 2 - column else column

private val WIDTHS = listOf(TapZones.EDGE, 1 - 2 * TapZones.EDGE, TapZones.EDGE)

@Composable
private fun SmallPage(actions: List<TapAction>, mirrored: Boolean) {
    val colors = MaterialTheme.colorScheme
    val on = colors.primary.copy(alpha = 0.35f).compositeOver(colors.background)
    Column(Modifier.width(62.dp).height(96.dp).border(1.dp, colors.outline)) {
        for (row in 0..2) Row(Modifier.weight(1f)) {
            for (column in 0..2) {
                val next = actions[partAt(row, column, mirrored)] == TapAction.NEXT_PAGE
                Box(Modifier.weight(WIDTHS[column]).fillMaxHeight().background(if (next) on else colors.background).border(0.5.dp, colors.outlineVariant))
            }
        }
    }
}

/** The nine parts over the page, and below them what the chosen one can do. */
@Composable
private fun OwnZones(zones: TapZones, mirrored: Boolean, onChange: ((TapZones) -> TapZones) -> Unit, onClose: () -> Unit) {
    var part by rememberSaveable { mutableStateOf<Int?>(null) }
    val colors = MaterialTheme.colorScheme
    BackHandler(enabled = part != null) { part = null }
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f)) {
            for (row in 0..2) Row(Modifier.weight(1f)) {
                for (column in 0..2) {
                    val here = partAt(row, column, mirrored)
                    val action = zones.own[here]
                    val next = action == TapAction.NEXT_PAGE
                    val name = stringResource(PLACES[row * 3 + column])
                    Box(
                        modifier = Modifier
                            .weight(WIDTHS[column])
                            .fillMaxHeight()
                            // The page shows through, so that everybody sees what these parts are parts of.
                            .background((if (next) colors.primary.copy(alpha = 0.22f).compositeOver(colors.background) else colors.background).copy(alpha = 0.9f))
                            .border(if (part == here) 2.dp else 0.5.dp, if (part == here) colors.primary else colors.outlineVariant)
                            .clickable(role = Role.Button) { part = here }
                            .semantics { contentDescription = name }
                            .padding(4.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(stringResource(action.label), color = if (next) colors.primary else colors.onSurface, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
        HorizontalDivider()
        val chosen = part
        Column(
            Modifier
                .fillMaxWidth()
                .then(if (chosen == null) Modifier else Modifier.fillMaxHeight(0.55f))
                .background(colors.surfaceContainer)
                .clickable(interactionSource = null, indication = null, onClick = {})
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)),
        ) {
            if (chosen == null) {
                Text(stringResource(R.string.zones_tap), Modifier.padding(start = 20.dp, top = 14.dp, end = 20.dp), style = MaterialTheme.typography.titleSmall)
                TextButton(onClose, Modifier.align(Alignment.End).padding(horizontal = 8.dp)) { Text(stringResource(R.string.zones_done)) }
            } else {
                Row(Modifier.fillMaxWidth().padding(start = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(PLACES[partAt(chosen / 3, chosen % 3, mirrored)]), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    MenuButton(R.drawable.ic_close, R.string.close, { part = null })
                }
                val fixed = zones.isOnlyMenu(chosen)
                if (fixed) Text(stringResource(R.string.zones_only_menu), Modifier.padding(start = 20.dp, end = 20.dp, bottom = 10.dp), color = colors.onSurfaceVariant)
                HorizontalDivider()
                Column(Modifier.verticalScroll(rememberScrollState()).selectableGroup()) {
                    for (action in TapAction.entries) {
                        val selected = zones.own[chosen] == action
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .selectable(selected, enabled = !fixed || selected, role = Role.RadioButton) {
                                    onChange { it.with(chosen, action) }
                                    part = null
                                }
                                .heightIn(min = 48.dp)
                                .padding(horizontal = 20.dp),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            Text(
                                text = stringResource(action.label),
                                color = if (selected) colors.primary else if (fixed) colors.outline else colors.onSurface,
                                fontWeight = if (selected) FontWeight.Bold else null,
                            )
                        }
                    }
                }
            }
        }
    }
}

private val PLACES = listOf(
    R.string.zone_top_left, R.string.zone_top, R.string.zone_top_right, R.string.zone_left, R.string.zone_middle, R.string.zone_right, R.string.zone_bottom_left, R.string.zone_bottom, R.string.zone_bottom_right,
)

private val TapLayout.label: Int
    @StringRes get() = when (this) {
        TapLayout.SIDES -> R.string.zones_sides
        TapLayout.ONE_HAND -> R.string.zones_hand
        TapLayout.ABOVE_AND_BELOW -> R.string.zones_above
        TapLayout.OWN -> R.string.zones_own
    }

private val TapLayout.about: Int
    @StringRes get() = when (this) {
        TapLayout.SIDES -> R.string.zones_sides_about
        TapLayout.ONE_HAND -> R.string.zones_hand_about
        TapLayout.ABOVE_AND_BELOW -> R.string.zones_above_about
        TapLayout.OWN -> R.string.zones_own_about
    }

private val TapAction.label: Int
    @StringRes get() = when (this) {
        TapAction.NEXT_PAGE -> R.string.tap_next_page
        TapAction.PREVIOUS_PAGE -> R.string.tap_previous_page
        TapAction.MENU -> R.string.tap_menu
        TapAction.BOOKMARK -> R.string.tap_bookmark
        TapAction.CONTENTS -> R.string.contents
        TapAction.SEARCH -> R.string.tap_search
        TapAction.NEXT_CHAPTER -> R.string.chapter_next
        TapAction.PREVIOUS_CHAPTER -> R.string.chapter_previous
        TapAction.BACK -> R.string.tap_back
        TapAction.NOTHING -> R.string.tap_nothing
    }
