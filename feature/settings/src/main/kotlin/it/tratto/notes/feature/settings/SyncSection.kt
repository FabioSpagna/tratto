package it.tratto.notes.feature.settings

import android.net.Uri
import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import it.tratto.notes.core.designsystem.theme.TrattoTheme
import it.tratto.notes.core.sync.ProbeStep
import it.tratto.notes.core.sync.SyncDestination
import it.tratto.notes.core.sync.SyncError
import it.tratto.notes.core.sync.SyncStatus

/** What the sync section can ask for. */
internal interface SyncActions {
    fun connectSynology(address: String, user: String, password: String, folder: String, code: String?, certificate: String?)
    fun connectFile(file: Uri)
    fun connectWebDav(url: String, user: String, password: String)
    fun syncNow()
    fun disconnect()
}

private enum class Setup { NONE, SYNOLOGY, WEBDAV }

private const val MIME_ZIP = "application/zip"
private const val SYNC_FILE_NAME = "Tratto-sync.zip"

/**
 * Sync (docs/SYNC.md): the notebooks live as open files (SVG + Markdown) in one sync file picked like a backup
 * (Google Drive, DS file, Synology Drive…), or in a folder of a Synology NAS or another WebDAV server. When connected: where to, when last, "Sync now" and "Disconnect".
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SyncSection(status: SyncStatus, actions: SyncActions) {
    val colors = TrattoTheme.colors
    var setup by rememberSaveable { mutableStateOf(Setup.NONE) }
    val createFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(MIME_ZIP)) { it?.let(actions::connectFile) }
    val openFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(actions::connectFile) }
    // The dialog stays while the NAS asks for the code or about its certificate, and closes once connected.
    LaunchedEffect(status.destination) { if (status.destination != null) setup = Setup.NONE }
    when (setup) {
        Setup.SYNOLOGY -> SynologyDialog(status, actions, onDismiss = { setup = Setup.NONE })
        Setup.WEBDAV -> WebDavDialog(onConnect = { url, user, password -> setup = Setup.NONE; actions.connectWebDav(url, user, password) }, onDismiss = { setup = Setup.NONE })
        Setup.NONE -> Unit
    }

    Column(Modifier.padding(horizontal = 24.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val destination = status.destination
        if (destination == null) {
            Text(stringResource(R.string.sync_hint), style = MaterialTheme.typography.bodySmall, color = colors.inkMuted)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                InkButton(R.string.sync_file_create, enabled = !status.running) { createFile.launch(SYNC_FILE_NAME) }
                InkButton(R.string.sync_file_open, enabled = !status.running) { openFile.launch(arrayOf(MIME_ZIP, "application/octet-stream")) }
            }
            Text(stringResource(R.string.sync_file_hint), style = MaterialTheme.typography.bodySmall, color = colors.inkMuted)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { setup = Setup.SYNOLOGY }, enabled = !status.running) { Text(stringResource(R.string.sync_synology), color = colors.inkMuted) }
                TextButton(onClick = { setup = Setup.WEBDAV }, enabled = !status.running) { Text(stringResource(R.string.sync_other_server), color = colors.inkMuted) }
            }
        } else {
            val name = when (destination) {
                is SyncDestination.Synology -> stringResource(R.string.sync_synology_at, destination.label)
                is SyncDestination.File -> destination.label
                is SyncDestination.WebDav -> destination.label
            }
            Text(stringResource(R.string.sync_connected, name), style = MaterialTheme.typography.titleSmall)
            Text(lastSyncText(status), style = MaterialTheme.typography.bodyMedium, color = colors.inkMuted)
            status.lastReport?.takeIf { it.uploaded + it.downloaded + it.merged > 0 }?.let { r ->
                Text(stringResource(R.string.sync_report, r.uploaded, r.downloaded, r.merged), style = MaterialTheme.typography.bodySmall, color = colors.inkMuted)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                InkButton(R.string.sync_now, enabled = !status.running, onClick = actions::syncNow)
                TextButton(onClick = actions::disconnect, enabled = !status.running) { Text(stringResource(R.string.sync_disconnect), color = colors.inkMuted) }
            }
        }
        if (status.running) LinearProgressIndicator(color = colors.ink, trackColor = colors.hairline)
        if (setup == Setup.NONE) ErrorText(status)
    }
}

@Composable
private fun ErrorText(status: SyncStatus) {
    val colors = TrattoTheme.colors
    status.error?.let { Text(stringResource(errorText(it)), style = MaterialTheme.typography.bodyMedium, color = colors.danger) }
    status.failedTrial.filter { !it.ok }.forEach { step ->
        Row {
            Text("✗", color = colors.danger, modifier = Modifier.width(24.dp))
            Column {
                Text(stringResource(stepLabel(step.step)), style = MaterialTheme.typography.bodyMedium)
                if (step.detail.isNotBlank()) Text(step.detail, style = MaterialTheme.typography.bodySmall, color = colors.inkMuted)
            }
        }
    }
}

@Composable
private fun lastSyncText(status: SyncStatus): String = if (status.lastSyncMillis == 0L) {
    stringResource(R.string.sync_never)
} else {
    val context = LocalContext.current
    val time = DateUtils.formatDateTime(context, status.lastSyncMillis, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME)
    stringResource(R.string.sync_last, time)
}

@Composable
private fun InkButton(label: Int, enabled: Boolean = true, onClick: () -> Unit) {
    val colors = TrattoTheme.colors
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        border = BorderStroke(1.dp, if (enabled) colors.ink else colors.hairline),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.ink),
    ) { Text(stringResource(label)) }
}

/**
 * Synology sign-in as in DS file: address, account, folder. If the NAS asks for the two-step code, a field for
 * it appears; if its certificate is not trusted, its fingerprint is shown to accept.
 */
@Composable
private fun SynologyDialog(status: SyncStatus, actions: SyncActions, onDismiss: () -> Unit) {
    val colors = TrattoTheme.colors
    var address by rememberSaveable { mutableStateOf("") }
    var user by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") } // never saved in the instance state
    var folder by rememberSaveable { mutableStateOf("/home/Tratto") }
    var code by rememberSaveable { mutableStateOf("") }
    var trusted by rememberSaveable { mutableStateOf<String?>(null) }
    val valid = address.isNotBlank() && user.isNotBlank() && password.isNotEmpty() && (!status.synologyNeedsCode || code.length >= CODE_DIGITS)
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.paper,
        tonalElevation = 0.dp,
        title = { Text(stringResource(R.string.sync_synology_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.sync_synology_hint), style = MaterialTheme.typography.bodySmall, color = colors.inkMuted)
                OutlinedTextField(address, { address = it.trim() }, label = { Text(stringResource(R.string.sync_synology_address)) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
                OutlinedTextField(user, { user = it }, label = { Text(stringResource(R.string.sync_webdav_user)) }, singleLine = true)
                OutlinedTextField(password, { password = it }, label = { Text(stringResource(R.string.sync_webdav_password)) }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                OutlinedTextField(folder, { folder = it.trim() }, label = { Text(stringResource(R.string.sync_synology_folder)) }, singleLine = true)
                if (status.synologyNeedsCode) {
                    Text(stringResource(R.string.sync_synology_code_hint), style = MaterialTheme.typography.bodyMedium)
                    OutlinedTextField(code, { code = it.filter(Char::isDigit).take(8) }, label = { Text(stringResource(R.string.sync_synology_code)) }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword))
                }
                status.untrustedCertificate?.let { fingerprint ->
                    Text(stringResource(R.string.sync_synology_certificate, fingerprint), style = MaterialTheme.typography.bodySmall, color = colors.danger)
                    TextButton(onClick = { trusted = fingerprint; actions.connectSynology(address, user, password, folder, null, fingerprint) }) {
                        Text(stringResource(R.string.sync_synology_trust), color = colors.ink)
                    }
                }
                if (status.running) LinearProgressIndicator(color = colors.ink, trackColor = colors.hairline)
                ErrorText(status)
            }
        },
        confirmButton = {
            TextButton(
                onClick = { actions.connectSynology(address, user, password, folder, code.takeIf { status.synologyNeedsCode }, trusted) },
                enabled = valid && !status.running,
            ) { Text(stringResource(R.string.sync_webdav_connect), color = colors.ink) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_back), color = colors.inkMuted) } },
    )
}

/** Address, user and password of a WebDAV folder (Nextcloud, ownCloud, other NAS). */
@Composable
private fun WebDavDialog(onConnect: (String, String, String) -> Unit, onDismiss: () -> Unit) {
    val colors = TrattoTheme.colors
    var url by rememberSaveable { mutableStateOf("") }
    var user by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") } // never saved in the instance state
    // An address typed without "https://" gets it; plain http is not allowed (passwords would travel in clear).
    val address = if ("://" in url) url else "https://$url"
    val valid = address.startsWith("https://") && address.length > "https://x".length && user.isNotBlank() && password.isNotEmpty()
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.paper,
        tonalElevation = 0.dp,
        title = { Text(stringResource(R.string.sync_webdav_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.sync_webdav_hint), style = MaterialTheme.typography.bodySmall, color = colors.inkMuted)
                OutlinedTextField(url, { url = it.trim() }, label = { Text(stringResource(R.string.sync_webdav_url)) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
                OutlinedTextField(user, { user = it }, label = { Text(stringResource(R.string.sync_webdav_user)) }, singleLine = true)
                OutlinedTextField(password, { password = it }, label = { Text(stringResource(R.string.sync_webdav_password)) }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                if (address.startsWith("http://")) {
                    Text(stringResource(R.string.sync_webdav_https_only), style = MaterialTheme.typography.bodySmall, color = colors.danger)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConnect(address, user, password) }, enabled = valid) { Text(stringResource(R.string.sync_webdav_connect), color = colors.ink) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_back), color = colors.inkMuted) } },
    )
}

private fun errorText(error: SyncError) = when (error) {
    SyncError.OFFLINE -> R.string.sync_error_offline
    SyncError.UNREACHABLE -> R.string.sync_error_unreachable
    SyncError.CERTIFICATE -> R.string.sync_error_certificate
    SyncError.NOT_WEBDAV -> R.string.sync_error_not_webdav
    SyncError.ACCESS_DENIED -> R.string.sync_error_denied
    SyncError.ACCESS_LOST -> R.string.sync_error_lost
    SyncError.NO_SPACE -> R.string.sync_error_space
    SyncError.FOLDER_UNSUITABLE -> R.string.sync_error_unsuitable
    SyncError.OTHER -> R.string.sync_error_other
}

private fun stepLabel(step: ProbeStep.Step) = when (step) {
    ProbeStep.Step.CREATE_FOLDER -> R.string.sync_step_create
    ProbeStep.Step.WRITE_SMALL -> R.string.sync_step_write_small
    ProbeStep.Step.LIST -> R.string.sync_step_list
    ProbeStep.Step.READ_BACK -> R.string.sync_step_read
    ProbeStep.Step.OVERWRITE -> R.string.sync_step_overwrite
    ProbeStep.Step.WRITE_LARGE -> R.string.sync_step_write_large
    ProbeStep.Step.READ_LARGE -> R.string.sync_step_read_large
    ProbeStep.Step.MANY_FILES -> R.string.sync_step_many
    ProbeStep.Step.CLEAN_UP -> R.string.sync_step_clean
}

private const val CODE_DIGITS = 6
