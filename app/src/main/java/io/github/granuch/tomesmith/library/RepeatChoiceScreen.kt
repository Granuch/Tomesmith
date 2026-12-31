package io.github.granuch.tomesmith.library

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.granuch.tomesmith.R
import io.github.granuch.tomesmith.ui.ActionButton
import io.github.granuch.tomesmith.ui.MenuButton
import io.github.granuch.tomesmith.ui.ScreenHeader
import io.github.granuch.tomesmith.ui.SectionTitle
import io.github.granuch.tomesmith.ui.Segments
import io.github.granuch.tomesmith.ui.isLow
import java.time.ZoneId

/** How many new words a day one can choose. Null is no limit. */
private val PER_DAY = listOf(0, 5, 10, 20, null)

@get:StringRes
private val RepeatSet.title: Int
    get() = when (this) {
        RepeatSet.TODAY -> R.string.repeat_today
        RepeatSet.WAITING -> R.string.repeat_waiting
        RepeatSet.NEW -> R.string.repeat_new
        RepeatSet.FORGOTTEN -> R.string.repeat_forgotten
        RepeatSet.ALL -> R.string.repeat_all
    }

/** Which words are repeated, in which order, and how many new ones come on a day. A search in the list of words counts here too. */
@Composable
fun RepeatChoiceScreen(
    state: WordsState,
    query: String,
    onPerDay: (Int?) -> Unit,
    onMixed: (Boolean) -> Unit,
    onRepeat: (RepeatSet) -> Unit,
    onBack: () -> Unit,
    contentPadding: PaddingValues,
) {
    val direction = LocalLayoutDirection.current
    val words = remember(state.words, query) { state.words.only(query) }
    val waiting = remember(words, state) { waitingWords(words, state, System.currentTimeMillis(), ZoneId.systemDefault()) }
    // It always begins with today. An empty set cannot be chosen, and one can become empty by the number of new words.
    var wanted by rememberSaveable { mutableStateOf(RepeatSet.TODAY) }
    val set = if (waiting.count(wanted) > 0) wanted else RepeatSet.entries.firstOrNull { waiting.count(it) > 0 }
    val repeat = @Composable { ActionButton(stringResource(R.string.words_repeat, set?.let(waiting::count) ?: 0), { set?.let(onRepeat) }, Modifier.fillMaxWidth(), enabled = set != null) }
    // Sideways a button that always stays would take a third of the room.
    val low = isLow()
    Column(
        Modifier.fillMaxSize().padding(
            start = contentPadding.calculateStartPadding(direction), top = contentPadding.calculateTopPadding(),
            end = contentPadding.calculateEndPadding(direction), bottom = contentPadding.calculateBottomPadding(),
        ),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            MenuButton(R.drawable.ic_back, R.string.back, onBack)
            ScreenHeader(stringResource(R.string.repeat_choice), Modifier.padding(end = 20.dp))
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 20.dp)) {
            Column(Modifier.selectableGroup()) {
                for (one in RepeatSet.entries) {
                    val about = when (one) {
                        RepeatSet.TODAY -> waiting.today()
                        RepeatSet.WAITING -> stringResource(R.string.repeat_waiting_about)
                        RepeatSet.NEW -> null
                        RepeatSet.FORGOTTEN -> stringResource(R.string.repeat_forgotten_about)
                        RepeatSet.ALL -> stringResource(R.string.repeat_all_about)
                    }
                    SetRow(stringResource(one.title), about, waiting.count(one), one == set) { wanted = one }
                }
            }
            if (set == RepeatSet.FORGOTTEN || set == RepeatSet.ALL) Quiet(stringResource(R.string.repeat_early), Modifier.padding(start = 34.dp, top = 4.dp))
            SectionTitle(stringResource(R.string.repeat_order))
            Segments(listOf(stringResource(R.string.repeat_in_turn), stringResource(R.string.repeat_mixed)), if (state.repetition.mixed) 1 else 0, { onMixed(it == 1) })
            SectionTitle(stringResource(R.string.repeat_per_day))
            Segments(PER_DAY.map { it?.toString() ?: stringResource(R.string.repeat_per_day_all) }, PER_DAY.indexOf(state.repetition.newPerDay).takeIf { it >= 0 }, { onPerDay(PER_DAY[it]) })
            Quiet(stringResource(R.string.words_repeat_about), Modifier.padding(top = 16.dp, bottom = 16.dp))
            if (low) repeat()
        }
        if (!low) {
            HorizontalDivider()
            Column(Modifier.padding(horizontal = 20.dp, vertical = 14.dp)) { repeat() }
        }
    }
}

@Composable
private fun SetRow(name: String, about: String?, count: Int, selected: Boolean, onChoose: () -> Unit) {
    val enabled = count > 0
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 54.dp)
            .selectable(selected, enabled, Role.RadioButton, onClick = onChoose)
            .alpha(if (enabled) 1f else 0.5f)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected, onClick = null, enabled = enabled)
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(name)
            if (about != null) Quiet(about)
        }
        Text(
            text = count.toString(),
            color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            fontWeight = if (selected) FontWeight.Bold else null,
        )
    }
}

@Composable
private fun Quiet(text: String, modifier: Modifier = Modifier) = Text(text, modifier, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
