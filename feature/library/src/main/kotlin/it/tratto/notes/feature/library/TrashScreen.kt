package it.tratto.notes.feature.library

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import it.tratto.notes.core.designsystem.R as DesignR
import it.tratto.notes.core.designsystem.theme.TrattoTheme
import it.tratto.notes.core.model.NotebookId

/** Trashed notebooks: restore, delete forever, empty the trash (with confirmation). */
@Composable
fun TrashScreen(onBack: () -> Unit, viewModel: LibraryViewModel = hiltViewModel()) {
    val trash by viewModel.trash.collectAsStateWithLifecycle()
    var confirm by rememberSaveable { mutableStateOf<String?>(null) } // notebook key, or "" for "empty trash"
    val colors = TrattoTheme.colors

    Surface(Modifier.fillMaxSize(), color = colors.paper) {
        Column(Modifier.safeDrawingPadding()) {
            Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(painterResource(DesignR.drawable.ic_arrow_back), stringResource(R.string.action_back), tint = colors.ink)
                }
                Text(stringResource(R.string.trash_title), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                if (trash.isNotEmpty()) {
                    TextButton(onClick = { confirm = "" }) { Text(stringResource(R.string.trash_empty_action), color = colors.danger) }
                }
            }
            if (trash.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(stringResource(R.string.trash_empty), color = colors.inkMuted)
                }
            }
            LazyColumn {
                items(trash, key = { it.id.value }) { notebook ->
                    Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(28.dp, 40.dp).clip(RoundedCornerShape(3.dp)).background(Color(notebook.coverArgb)))
                        Text(notebook.title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f).padding(start = 16.dp))
                        TextButton(onClick = { viewModel.restore(notebook.id) }) { Text(stringResource(R.string.trash_restore), color = colors.ink) }
                        TextButton(onClick = { confirm = notebook.id.value.toString() }) {
                            Text(stringResource(R.string.trash_delete_forever), color = colors.danger)
                        }
                    }
                    HorizontalDivider(color = colors.hairline)
                }
            }
        }
    }

    confirm?.let { key ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            containerColor = colors.paper,
            tonalElevation = 0.dp,
            text = { Text(stringResource(if (key.isEmpty()) R.string.trash_empty_confirm else R.string.trash_delete_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    if (key.isEmpty()) viewModel.emptyTrash() else viewModel.deleteForever(NotebookId(java.util.UUID.fromString(key)))
                    confirm = null
                }) { Text(stringResource(R.string.trash_delete_forever), color = colors.danger) }
            },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text(stringResource(R.string.action_cancel), color = colors.inkMuted) } },
        )
    }
}
