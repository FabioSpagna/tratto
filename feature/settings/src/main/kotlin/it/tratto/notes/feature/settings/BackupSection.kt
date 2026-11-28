package it.tratto.notes.feature.settings

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import it.tratto.notes.core.data.BackupError
import it.tratto.notes.core.designsystem.theme.TrattoTheme
import java.time.LocalDate

/** Where a backup or restore is. */
sealed interface BackupStatus {
    data object Idle : BackupStatus
    data object Working : BackupStatus
    data object Saved : BackupStatus
    data class Failed(val error: BackupError) : BackupStatus
}

/**
 * "Save a backup" to a file the user picks, "Restore" from one after a clear warning (it replaces everything and
 * restarts the app). Results and errors are shown in plain words.
 */
@Composable
internal fun BackupSection(status: BackupStatus, onBackup: (Uri, String) -> Unit, onRestore: (Uri) -> Unit, onDismiss: () -> Unit) {
    val colors = TrattoTheme.colors
    val context = LocalContext.current
    val version = context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
    var pendingRestore by rememberSaveable { mutableStateOf<Uri?>(null) }
    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(MIME_ZIP)) { uri -> uri?.let { onBackup(it, version) } }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> pendingRestore = uri }
    Column(Modifier.padding(horizontal = 24.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.backup_hint), style = MaterialTheme.typography.bodySmall, color = colors.inkMuted)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = { create.launch("tratto-backup-${LocalDate.now()}.zip") }, enabled = status != BackupStatus.Working) {
                Text(stringResource(R.string.backup_save))
            }
            OutlinedButton(onClick = { open.launch(arrayOf(MIME_ZIP, "application/octet-stream")) }, enabled = status != BackupStatus.Working) {
                Text(stringResource(R.string.backup_restore))
            }
        }
        when (status) {
            BackupStatus.Working -> LinearProgressIndicator(color = colors.ink, trackColor = colors.hairline)
            BackupStatus.Saved -> Text(stringResource(R.string.backup_saved), style = MaterialTheme.typography.bodyMedium)
            is BackupStatus.Failed -> Text(stringResource(errorText(status.error)), style = MaterialTheme.typography.bodyMedium, color = colors.danger)
            BackupStatus.Idle -> Unit
        }
        if (status is BackupStatus.Saved || status is BackupStatus.Failed) {
            TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.ok), color = colors.ink) }
        }
    }
    pendingRestore?.let { uri ->
        AlertDialog(
            onDismissRequest = { pendingRestore = null },
            containerColor = colors.paper,
            tonalElevation = 0.dp,
            title = { Text(stringResource(R.string.backup_restore_title)) },
            text = { Text(stringResource(R.string.backup_restore_message)) },
            confirmButton = {
                TextButton(onClick = { pendingRestore = null; onRestore(uri) }) { Text(stringResource(R.string.backup_restore_confirm), color = colors.danger) }
            },
            dismissButton = { TextButton(onClick = { pendingRestore = null }) { Text(stringResource(R.string.action_back), color = colors.ink) } },
        )
    }
}

private fun errorText(error: BackupError) = when (error) {
    BackupError.NOT_A_BACKUP -> R.string.backup_error_not_backup
    BackupError.DAMAGED -> R.string.backup_error_damaged
    BackupError.TOO_NEW -> R.string.backup_error_too_new
    BackupError.IO -> R.string.backup_error_io
}

private const val MIME_ZIP = "application/zip"
