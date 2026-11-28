package it.tratto.notes.feature.editor.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import it.tratto.notes.core.designsystem.theme.TrattoTheme
import it.tratto.notes.feature.editor.ErasedNotice
import it.tratto.notes.feature.editor.R
import kotlinx.coroutines.delay

/** "N words deleted · Undo" after a scribble: ink-colored strip, gone after a few seconds (docs: "Cancellare A"). */
@Composable
internal fun UndoNotice(notice: ErasedNotice, onUndo: () -> Unit, onTimeout: () -> Unit, modifier: Modifier = Modifier) {
    val colors = TrattoTheme.colors
    val timeout by rememberUpdatedState(onTimeout)
    LaunchedEffect(notice.id) {
        delay(NOTICE_MILLIS)
        timeout()
    }
    Row(
        modifier.clip(RoundedCornerShape(6.dp)).background(colors.ink).padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(pluralStringResource(R.plurals.erased_words, notice.words, notice.words), color = colors.paper)
        TextButton(onClick = onUndo) {
            Text(stringResource(R.string.action_undo), color = colors.paper, textDecoration = TextDecoration.Underline)
        }
    }
}

private const val NOTICE_MILLIS = 5_000L
