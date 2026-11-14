package it.tratto.notes.feature.editor.ui

import android.content.ClipData
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import it.tratto.notes.core.designsystem.theme.TrattoTheme
import it.tratto.notes.core.recognition.ModelState
import it.tratto.notes.feature.editor.EditorMessage
import it.tratto.notes.feature.editor.R
import java.util.Locale
import kotlinx.coroutines.launch

/** Actions on a lasso selection: a slim paperAlt bar with hairline border (docs/DESIGN.md). */
@Composable
internal fun SelectionBar(recognizing: Boolean, onConvert: () -> Unit, onDelete: () -> Unit, onCancel: () -> Unit, modifier: Modifier = Modifier) {
    val colors = TrattoTheme.colors
    Row(
        modifier
            .clip(RoundedCornerShape(8.dp))
            .background(colors.paperAlt)
            .border(1.dp, colors.hairline, RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (recognizing) {
            CircularProgressIndicator(Modifier.padding(12.dp).heightIn(max = 20.dp), color = colors.ink, strokeWidth = 1.5.dp)
        } else {
            TextButton(onClick = onConvert) { Text(stringResource(R.string.selection_convert), color = colors.ink) }
        }
        TextButton(onClick = onDelete) { Text(stringResource(R.string.selection_delete), color = colors.danger) }
        TextButton(onClick = onCancel) { Text(stringResource(R.string.selection_cancel), color = colors.inkMuted) }
    }
}

/** Short model status for the top bar, e.g. "IT" when ready. */
@Composable
internal fun modelStatusLabel(state: ModelState, language: String): String = when (state) {
    ModelState.Ready -> language.uppercase(Locale.ROOT)
    ModelState.Downloading -> stringResource(R.string.model_downloading)
    ModelState.Absent, ModelState.Unknown -> stringResource(R.string.model_absent)
    is ModelState.Failed -> stringResource(R.string.model_failed)
}

@Composable
internal fun ModelDownloadDialog(language: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val colors = TrattoTheme.colors
    val uiLocale = LocalConfiguration.current.locales[0]
    val languageName = Locale.forLanguageTag(language).getDisplayLanguage(uiLocale)
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.paper,
        tonalElevation = 0.dp,
        title = { Text(stringResource(R.string.model_download_title)) },
        text = { Text(stringResource(R.string.model_download_message, languageName)) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(stringResource(R.string.model_download_confirm), color = colors.ink) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel), color = colors.inkMuted) } },
    )
}

@Composable
internal fun MessageDialog(message: EditorMessage, onDismiss: () -> Unit) {
    val colors = TrattoTheme.colors
    val text = when (message) {
        EditorMessage.NOTHING_RECOGNIZED -> stringResource(R.string.message_nothing_recognized)
        EditorMessage.EXPORT_FAILED -> stringResource(R.string.message_export_failed)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.paper,
        tonalElevation = 0.dp,
        text = { Text(text) },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.ok), color = colors.ink) } },
    )
}
@Composable
internal fun TextBoxDialog(initial: String, onSave: (String) -> Unit, onDelete: () -> Unit, onDismiss: () -> Unit) {
    val colors = TrattoTheme.colors
    var text by rememberSaveable { mutableStateOf(initial) }
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.paper,
        tonalElevation = 0.dp,
        title = { Text(stringResource(R.string.textbox_title)) },
        text = { OutlinedTextField(value = text, onValueChange = { text = it }, modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp)) },
        confirmButton = {
            Row {
                TextButton(onClick = onDelete) { Text(stringResource(R.string.textbox_delete), color = colors.danger) }
                TextButton(onClick = { scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("Tratto", text))) } }) {
                    Text(stringResource(R.string.conversion_copy), color = colors.ink)
                }
                TextButton(onClick = { onSave(text) }, enabled = text.isNotBlank()) { Text(stringResource(R.string.action_save), color = colors.ink) }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel), color = colors.inkMuted) } },
    )
}
