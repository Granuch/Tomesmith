package io.github.granuch.tomesmith.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.granuch.tomesmith.R
import io.github.granuch.tomesmith.data.BEST_RATING

/**
 * Choices side by side in one frame. [chosen] is null when there is none. [strong] fills the chosen one with the accent
 * color, and [spoken] says what a screen reader reads for each of them, when its name alone says too little.
 */
@Composable
fun Segments(names: List<String>, chosen: Int?, onChoose: (Int) -> Unit, strong: Boolean = false, spoken: List<String>? = null) {
    val shape = MaterialTheme.shapes.small
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).clip(shape).border(1.dp, colors.outlineVariant, shape).selectableGroup()) {
        names.forEachIndexed { i, name ->
            val selected = i == chosen
            if (i > 0) VerticalDivider()
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .heightIn(min = 48.dp)
                    .background(if (!selected) colors.background else if (strong) colors.primary else colors.primaryContainer)
                    .selectable(selected, role = Role.RadioButton, onClick = { onChoose(i) })
                    .padding(horizontal = if (names.size > 5) 2.dp else 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = name,
                    modifier = if (spoken == null) Modifier else Modifier.semantics { contentDescription = spoken[i] },
                    color = if (!selected) colors.onSurfaceVariant else if (strong) colors.onPrimary else colors.primary,
                    fontWeight = if (selected) FontWeight.Bold else null,
                    textAlign = TextAlign.Center,
                    // With a large font the words shrink a little instead of being broken.
                    autoSize = TextAutoSize.StepBased(minFontSize = 10.sp, maxFontSize = LocalTextStyle.current.fontSize),
                    maxLines = 1,
                )
            }
        }
    }
}

/** How good a book is. Another tap on the same number takes the rating away. */
@Composable
fun RatingRow(rating: Int?, onRate: (Int?) -> Unit) {
    val numbers = (1..BEST_RATING).toList()
    Segments(
        names = numbers.map { it.toString() },
        chosen = rating?.let { it - 1 },
        onChoose = { onRate(if (it + 1 == rating) null else it + 1) },
        strong = true,
        spoken = numbers.map { stringResource(R.string.rating_value, it, BEST_RATING) },
    )
}
