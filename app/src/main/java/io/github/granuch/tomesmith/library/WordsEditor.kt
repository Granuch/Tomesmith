package io.github.granuch.tomesmith.library

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import io.github.granuch.tomesmith.R

/** The whole screen for words of the user. [old] is null for new ones, and [about] is what they are written about. */
@Composable
internal fun WordsEditor(title: String, hint: String, old: String?, onSave: (String) -> Unit, onClose: () -> Unit, about: @Composable () -> Unit) {
    val words = rememberTextFieldState(old.orEmpty())
    val entered = words.text.toString()
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .clickable(interactionSource = null, indication = null, onClick = {})
            // The insets include the keyboard.
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        FormHeader(title = title, changed = entered != old.orEmpty(), valid = old != null || entered.isNotBlank(), onSave = { onSave(entered) }, onBack = onClose)
        HorizontalDivider()
        about()
        BasicTextField(
            state = words,
            modifier = Modifier.weight(1f).fillMaxWidth().focusRequester(focus),
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            decorator = { field ->
                Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
                    Box {
                        if (entered.isEmpty()) Text(hint, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
                        field()
                    }
                }
            },
        )
    }
}

/** Writes what the user thinks of the book with this [title]. [review] is null for a new one. */
@Composable
internal fun ReviewEditor(title: String, review: String?, onSave: (String) -> Unit, onClose: () -> Unit) {
    var asking by rememberSaveable { mutableStateOf(false) }
    WordsEditor(
        title = stringResource(R.string.review_title),
        hint = stringResource(R.string.review_hint),
        old = review,
        // Nobody could write it again.
        onSave = { if (review != null && it.isBlank()) asking = true else onSave(it) },
        onClose = onClose,
        about = { Text(title, Modifier.padding(horizontal = 20.dp, vertical = 16.dp), style = MaterialTheme.typography.titleMedium) },
    )
    if (!asking) return
    AlertDialog(
        onDismissRequest = { asking = false },
        confirmButton = { TextButton({ asking = false; onSave("") }) { Text(stringResource(R.string.delete)) } },
        dismissButton = { TextButton({ asking = false }) { Text(stringResource(R.string.cancel)) } },
        text = { Text(stringResource(R.string.review_delete), color = MaterialTheme.colorScheme.onSurface) },
    )
}
