package it.tratto.notes.feature.library

import android.os.Parcelable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import it.tratto.notes.core.designsystem.theme.TrattoTheme
import kotlinx.parcelize.Parcelize

sealed interface NotebookDialogMode : Parcelable {
    @Parcelize data object Create : NotebookDialogMode
    @Parcelize data class Rename(val key: String, val title: String, val coverArgb: Int) : NotebookDialogMode
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NotebookDialog(mode: NotebookDialogMode, onDismiss: () -> Unit, onConfirm: (String, Int) -> Unit) {
    val colors = TrattoTheme.colors
    val rename = mode as? NotebookDialogMode.Rename
    val defaultTitle = stringResource(R.string.notebook_default_title)
    var title by rememberSaveable { mutableStateOf(rename?.title ?: "") }
    var cover by rememberSaveable { mutableIntStateOf(rename?.coverArgb ?: CoverColors.first()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.paper,
        tonalElevation = 0.dp,
        title = { Text(stringResource(if (rename == null) R.string.notebook_new else R.string.notebook_edit)) },
        text = {
            Column {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it.take(80) },
                    label = { Text(stringResource(R.string.notebook_name)) },
                    placeholder = { Text(defaultTitle) },
                    singleLine = true,
                )
                Text(stringResource(R.string.notebook_cover), modifier = Modifier.padding(top = 16.dp, bottom = 4.dp), color = colors.inkMuted)
                FlowRow(Modifier.selectableGroup(), maxItemsInEachRow = 4) {
                    CoverColors.forEachIndexed { index, argb ->
                        val label = stringResource(R.string.notebook_cover_option, index + 1)
                        Box(
                            Modifier
                                .size(48.dp)
                                .selectable(selected = argb == cover, role = Role.RadioButton, onClick = { cover = argb })
                                .semantics { contentDescription = label },
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                Modifier
                                    .size(34.dp)
                                    .border(2.dp, if (argb == cover) colors.ink else Color.Transparent, CircleShape)
                                    .padding(4.dp)
                                    .clip(CircleShape)
                                    .background(Color(argb)),
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(title.ifBlank { defaultTitle }, cover) }) {
                Text(stringResource(R.string.action_save), color = colors.ink)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel), color = colors.inkMuted) }
        },
    )
}
