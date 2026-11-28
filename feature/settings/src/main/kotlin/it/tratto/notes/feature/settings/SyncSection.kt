package it.tratto.notes.feature.settings

import android.content.Context
import android.app.PendingIntent
import android.net.Uri
import androidx.activity.result.IntentSenderRequest
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.runtime.LaunchedEffect
import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import it.tratto.notes.core.designsystem.theme.TrattoTheme
import it.tratto.notes.core.sync.ProbeStep
import it.tratto.notes.core.sync.SyncDestination
import it.tratto.notes.core.sync.SyncError
import it.tratto.notes.core.sync.SyncStatus

/** The app behind a folder (e.g. "Drive"), from the authority of its documents provider. */
internal fun providerName(context: Context, tree: Uri): String {
    val authority = tree.authority.orEmpty()
    val pm = context.packageManager
    return pm.resolveContentProvider(authority, 0)?.applicationInfo?.loadLabel(pm)?.toString()?.takeIf { it.isNotBlank() } ?: authority
}

/** What the sync section can ask for. */
internal interface SyncActions {
    fun startGoogleDrive()
    fun googleDriveResult(data: android.content.Intent?)
    fun connectFolder(tree: Uri, label: String)
    fun connectWebDav(url: String, user: String, password: String)
    fun syncNow()
    fun disconnect()
}

/**
 * Sync (docs/SYNC.md): a folder of a cloud app (Google Drive, Dropbox, OneDrive, DS file, Nextcloud…) or a WebDAV
 * server / NAS. When connected: where to, when last, "Sync now" and "Disconnect". Errors in plain words.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SyncSection(status: SyncStatus, googleScreen: PendingIntent?, actions: SyncActions) {
    val colors = TrattoTheme.colors
    val context = LocalContext.current
    var choosing by rememberSaveable { mutableStateOf(false) }
    var webDav by rememberSaveable { mutableStateOf(false) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let { actions.connectFolder(it, providerName(context, it)) }
    }
    val google = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        actions.googleDriveResult(result.data)
    }
    LaunchedEffect(googleScreen) {
        googleScreen?.let { google.launch(IntentSenderRequest.Builder(it.intentSender).build()) }
    }
    if (choosing) {
        CloudAppChooser(
            onOpen = { choosing = false; pick.launch(null) },
            onWebDav = { choosing = false; webDav = true },
            onDismiss = { choosing = false },
        )
    }
    if (webDav) WebDavDialog(onConnect = { url, user, password -> webDav = false; actions.connectWebDav(url, user, password) }, onDismiss = { webDav = false })

    Column(Modifier.padding(horizontal = 24.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val destination = status.destination
        if (destination == null) {
            Text(stringResource(R.string.sync_hint), style = MaterialTheme.typography.bodySmall, color = colors.inkMuted)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                InkButton(R.string.sync_google_drive, enabled = !status.running, onClick = actions::startGoogleDrive)
                InkButton(R.string.sync_choose_webdav, enabled = !status.running) { webDav = true }
                InkButton(R.string.sync_choose_cloud, enabled = !status.running) { choosing = true }
            }
        } else {
            val name = when (destination) {
                is SyncDestination.Folder -> destination.label
                is SyncDestination.WebDav -> destination.label
                is SyncDestination.GoogleDrive -> stringResource(R.string.sync_google_drive_account, destination.account)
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

/** Address, user and password of a WebDAV folder, with examples for the common servers. */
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

/**
 * Which cloud app to use, and how to reach it in the system picker (it opens on local storage: the cloud apps
 * are in its side menu). Apps that do not offer folders simply do not show up there.
 */
@Composable
private fun CloudAppChooser(onOpen: () -> Unit, onWebDav: () -> Unit, onDismiss: () -> Unit) {
    val colors = TrattoTheme.colors
    val context = LocalContext.current
    val apps = remember { installedCloudApps(context) }
    var chosen by remember { mutableStateOf<CloudApp?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.paper,
        tonalElevation = 0.dp,
        title = { Text(stringResource(R.string.sync_choose_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val app = chosen
                if (app == null) {
                    if (apps.isEmpty()) Text(stringResource(R.string.sync_choose_none), color = colors.inkMuted)
                    apps.forEach { candidate ->
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable { chosen = candidate },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Image(remember(candidate) { candidate.icon.toBitmap(96, 96).asImageBitmap() }, null, Modifier.size(32.dp))
                            Text(candidate.label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 16.dp))
                        }
                    }
                } else {
                    val text = when (folderSupport(app.packageName)) {
                        FolderSupport.PICKER -> stringResource(R.string.sync_choose_steps, app.label)
                        FolderSupport.WEBDAV -> stringResource(R.string.sync_choose_use_webdav, app.label)
                        FolderSupport.NONE -> stringResource(R.string.sync_choose_unsupported, app.label)
                    }
                    Text(text, style = MaterialTheme.typography.bodyLarge)
                }
            }
        },
        confirmButton = {
            when (chosen?.let { folderSupport(it.packageName) }) {
                FolderSupport.PICKER -> TextButton(onClick = onOpen) { Text(stringResource(R.string.sync_choose_open), color = colors.ink) }
                FolderSupport.WEBDAV -> TextButton(onClick = onWebDav) { Text(stringResource(R.string.sync_choose_webdav), color = colors.ink) }
                FolderSupport.NONE, null -> Unit
            }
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
