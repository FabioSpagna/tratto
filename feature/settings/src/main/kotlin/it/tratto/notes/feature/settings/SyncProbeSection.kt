package it.tratto.notes.feature.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import it.tratto.notes.core.designsystem.theme.TrattoTheme
import it.tratto.notes.core.sync.ProbeStep
import it.tratto.notes.core.sync.SafFolderTransport
import it.tratto.notes.core.sync.TransportProbe

/** Result of trying a cloud folder: which app provides it and how each step went. */
sealed interface ProbeState {
    data object Idle : ProbeState
    data class Running(val provider: String) : ProbeState
    data class Done(val provider: String, val steps: List<ProbeStep>) : ProbeState
}

/** Runs the provider trial on a folder picked with the system picker (keeps access to it across restarts). */
internal fun runProbe(context: Context, tree: Uri): Pair<String, List<ProbeStep>> {
    val resolver = context.contentResolver
    resolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
    return providerName(context, tree) to TransportProbe.run(SafFolderTransport(resolver, tree))
}

/** The app behind a folder (e.g. "Drive", "Dropbox"), from the authority of its documents provider. */
internal fun providerName(context: Context, tree: Uri): String {
    val authority = tree.authority.orEmpty()
    val pm = context.packageManager
    val label = pm.resolveContentProvider(authority, 0)?.applicationInfo?.loadLabel(pm)?.toString()
    return if (label.isNullOrBlank()) authority else "$label ($authority)"
}

/**
 * Phase 6 trial (docs/SYNC.md): pick a folder in a cloud app and see whether sync can use it. Shown in Settings
 * until the real sync settings replace it.
 */
@Composable
internal fun SyncProbeSection(state: ProbeState, onPicked: (Uri) -> Unit) {
    val colors = TrattoTheme.colors
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri -> uri?.let(onPicked) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    if (choosing) CloudAppChooser(onOpen = { choosing = false; pick.launch(null) }, onDismiss = { choosing = false })
    Column(Modifier.padding(horizontal = 24.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.sync_probe_hint), style = MaterialTheme.typography.bodySmall, color = colors.inkMuted)
        OutlinedButton(
            onClick = { choosing = true },
            enabled = state !is ProbeState.Running,
            border = BorderStroke(1.dp, colors.ink),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.ink),
        ) { Text(stringResource(R.string.sync_probe_pick)) }
        when (state) {
            ProbeState.Idle -> Unit
            is ProbeState.Running -> {
                Text(state.provider, style = MaterialTheme.typography.titleSmall)
                LinearProgressIndicator(color = colors.ink, trackColor = colors.hairline)
            }
            is ProbeState.Done -> {
                Text(state.provider, style = MaterialTheme.typography.titleSmall)
                val allOk = state.steps.all { it.ok }
                Text(
                    stringResource(if (allOk) R.string.sync_probe_ok else R.string.sync_probe_failed),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (allOk) colors.ink else colors.danger,
                )
                state.steps.forEach { step ->
                    Row {
                        Text(if (step.ok) "✓" else "✗", color = if (step.ok) colors.ink else colors.danger, modifier = Modifier.width(24.dp))
                        Column {
                            Text("${stringResource(stepLabel(step.step))} · ${step.millis} ms", style = MaterialTheme.typography.bodyMedium)
                            if (step.detail.isNotBlank()) Text(step.detail, style = MaterialTheme.typography.bodySmall, color = colors.inkMuted)
                        }
                    }
                }
            }
        }
    }
}

/**
 * Which cloud app to use, and how to reach it in the system picker (it opens on local storage: the cloud apps
 * are in its side menu). Apps that do not offer folders simply do not show up there.
 */
@Composable
private fun CloudAppChooser(onOpen: () -> Unit, onDismiss: () -> Unit) {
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
                    Text(stringResource(R.string.sync_choose_steps, app.label), style = MaterialTheme.typography.bodyLarge)
                }
            }
        },
        confirmButton = {
            if (chosen != null) TextButton(onClick = onOpen) { Text(stringResource(R.string.sync_choose_open), color = colors.ink) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_back), color = colors.inkMuted) } },
    )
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
