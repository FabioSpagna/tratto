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
    Column(Modifier.padding(horizontal = 24.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.sync_probe_hint), style = MaterialTheme.typography.bodySmall, color = colors.inkMuted)
        OutlinedButton(
            onClick = { pick.launch(null) },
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
