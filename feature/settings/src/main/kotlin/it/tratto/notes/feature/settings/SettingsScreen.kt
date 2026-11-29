package it.tratto.notes.feature.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import android.text.format.Formatter
import it.tratto.notes.core.ai.LocalAiState
import it.tratto.notes.core.ai.PinnedModel
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.lifecycle.HiltViewModel
import it.tratto.notes.core.data.AppSettings
import it.tratto.notes.core.data.BackupManager
import it.tratto.notes.core.sync.SyncManager
import android.net.Uri
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import it.tratto.notes.core.data.PaperTheme
import it.tratto.notes.core.data.DoubleTapAction
import it.tratto.notes.core.data.PressureCurve
import it.tratto.notes.core.data.RecognitionLanguages
import it.tratto.notes.core.data.SideButtonAction
import it.tratto.notes.core.ai.LocalAi
import it.tratto.notes.core.designsystem.R as DesignR
import it.tratto.notes.core.designsystem.theme.TrattoTheme
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val settings: AppSettings,
    val localAi: LocalAi,
    private val backups: BackupManager,
    private val sync: SyncManager,
) : ViewModel(), SyncActions {
    val syncStatus = sync.status

    override fun connectFile(file: Uri) = sync.connectFile(file)

    override fun connectSynology(address: String, user: String, password: String, folder: String, code: String?, certificate: String?) =
        sync.connectSynology(address, user, password, folder, code, certificate)
    override fun connectWebDav(url: String, user: String, password: String) = sync.connectWebDav(url, user, password)
    override fun syncNow() = sync.syncNow()
    override fun disconnect() = sync.disconnect()

    private val _backup = MutableStateFlow<BackupStatus>(BackupStatus.Idle)
    val backup: StateFlow<BackupStatus> = _backup.asStateFlow()

    fun backupTo(target: Uri, appVersion: String) = runBackup { backups.backup(target, appVersion)?.let(BackupStatus::Failed) ?: BackupStatus.Saved }

    /** On success the app restarts with the restored notebooks, so only a failure comes back. */
    fun restoreFrom(source: Uri) = runBackup { BackupStatus.Failed(backups.restore(source)) }

    fun dismissBackupStatus() = _backup.update { BackupStatus.Idle }

    fun showIntroduction() = settings.setOnboardingDone(false)

    private fun runBackup(work: suspend () -> BackupStatus) {
        if (_backup.value == BackupStatus.Working) return
        _backup.value = BackupStatus.Working
        viewModelScope.launch { _backup.value = work() }
    }

    val paperTheme = settings.paperTheme
    val autoConvert = settings.autoConvert
    val strikeToErase = settings.strikeToErase
    fun setStrikeToErase(enabled: Boolean) = settings.setStrikeToErase(enabled)
    fun setPaperTheme(theme: PaperTheme) = settings.setPaperTheme(theme)
    fun setAutoConvert(enabled: Boolean) = settings.setAutoConvert(enabled)
    val doubleTap = settings.doubleTap
    fun setDoubleTap(action: DoubleTapAction) = settings.setDoubleTap(action)
    val sideButton = settings.sideButton
    fun setSideButton(action: SideButtonAction) = settings.setSideButton(action)
    val pressureCurve = settings.pressureCurve
    fun setPressureCurve(curve: PressureCurve) = settings.setPressureCurve(curve)
    val recognitionLanguage = settings.recognitionLanguage
    fun setRecognitionLanguage(tag: String) = settings.setRecognitionLanguage(tag)
}

private val doubleTapOptions = listOf(
    DoubleTapAction.ERASER to R.string.pen_eraser,
    DoubleTapAction.LASSO to R.string.pen_lasso,
    DoubleTapAction.UNDO to R.string.pen_undo,
    DoubleTapAction.NONE to R.string.pen_nothing,
)

private val sideButtonOptions = listOf(
    SideButtonAction.ERASER to R.string.pen_eraser,
    SideButtonAction.HIGHLIGHTER to R.string.pen_highlighter,
    SideButtonAction.NONE to R.string.pen_nothing,
)

private val pressureOptions = listOf(
    PressureCurve.SOFT to R.string.pressure_soft,
    PressureCurve.NORMAL to R.string.pressure_normal,
    PressureCurve.HARD to R.string.pressure_hard,
)

private val languageOptions = RecognitionLanguages.OFFERED.map { tag ->
    tag to if (tag == "it") R.string.settings_language_it else R.string.settings_language_en
}

private val paperOptions = listOf(
    PaperTheme.SYSTEM to R.string.settings_paper_system,
    PaperTheme.LIGHT to R.string.settings_paper_light,
    PaperTheme.DARK to R.string.settings_paper_dark,
)

@Composable
fun SettingsScreen(onBack: () -> Unit, viewModel: SettingsViewModel = hiltViewModel()) {
    val paper by viewModel.paperTheme.collectAsStateWithLifecycle()
    val autoConvert by viewModel.autoConvert.collectAsStateWithLifecycle()
    val strike by viewModel.strikeToErase.collectAsStateWithLifecycle()
    val doubleTap by viewModel.doubleTap.collectAsStateWithLifecycle()
    val sideButton by viewModel.sideButton.collectAsStateWithLifecycle()
    val pressure by viewModel.pressureCurve.collectAsStateWithLifecycle()
    val language by viewModel.recognitionLanguage.collectAsStateWithLifecycle()
    val colors = TrattoTheme.colors
    Surface(Modifier.fillMaxSize(), color = colors.paper) {
        Column(Modifier.safeDrawingPadding()) {
            // The bar stays at the top while the settings scroll under it.
            Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(painterResource(DesignR.drawable.ic_arrow_back), stringResource(R.string.action_back), tint = colors.ink)
                }
                Text(stringResource(R.string.settings_title), style = MaterialTheme.typography.headlineSmall)
            }
            HorizontalDivider(color = colors.hairline)
            Column(Modifier.verticalScroll(rememberScrollState())) {
            ChoiceSection(R.string.settings_paper, paperOptions, paper, viewModel::setPaperTheme, hint = R.string.settings_paper_hint)
            SwitchRow(R.string.settings_auto_convert, R.string.settings_auto_convert_hint, autoConvert, viewModel::setAutoConvert)
            SwitchRow(R.string.settings_strike, R.string.settings_strike_hint, strike, viewModel::setStrikeToErase)
            SectionTitle(R.string.settings_section_pen)
            ChoiceSection(R.string.settings_double_tap, doubleTapOptions, doubleTap, viewModel::setDoubleTap, hint = R.string.settings_double_tap_hint)
            ChoiceSection(R.string.settings_side_button, sideButtonOptions, sideButton, viewModel::setSideButton)
            ChoiceSection(R.string.settings_pressure, pressureOptions, pressure, viewModel::setPressureCurve)
            PressurePreview(pressure)
            SectionTitle(R.string.settings_section_language)
            ChoiceSection(R.string.settings_writing_language, languageOptions, language, viewModel::setRecognitionLanguage, hint = R.string.settings_writing_language_hint)
            AppLanguageSection()
            SectionTitle(R.string.sync_title)
            val syncStatus by viewModel.syncStatus.collectAsStateWithLifecycle()
            SyncSection(syncStatus, viewModel)
            SectionTitle(R.string.backup_title)
            val backupStatus by viewModel.backup.collectAsStateWithLifecycle()
            BackupSection(backupStatus, viewModel::backupTo, viewModel::restoreFrom, viewModel::dismissBackupStatus)
            LocalAiSection(viewModel.localAi)
            TextButton(onClick = viewModel::showIntroduction, modifier = Modifier.padding(horizontal = 12.dp)) {
                Text(stringResource(R.string.intro_again), color = colors.ink)
            }
            InfoSection()
            }
        }
    }
}

@Composable
private fun SectionTitle(title: Int) {
    Column(Modifier.padding(start = 24.dp, end = 24.dp, top = 24.dp)) {
        HorizontalDivider(color = TrattoTheme.colors.hairline)
        Text(stringResource(title), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 16.dp))
    }
}

@Composable
private fun SwitchRow(title: Int, hint: Int, checked: Boolean, onChange: (Boolean) -> Unit) {
    val colors = TrattoTheme.colors
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .toggleable(value = checked, role = Role.Switch, onValueChange = onChange)
            .padding(horizontal = 24.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(hint), style = MaterialTheme.typography.bodySmall, color = colors.inkMuted)
        }
        Switch(
            checked = checked,
            onCheckedChange = null,
            colors = SwitchDefaults.colors(checkedTrackColor = colors.ink, checkedThumbColor = colors.paper),
        )
    }
}
/** What stays on the tablet, what uses the network, how recognition and AI work, and the licenses. */
@Composable
private fun InfoSection() {
    val colors = TrattoTheme.colors
    Column(Modifier.padding(horizontal = 24.dp, vertical = 16.dp)) {
        HorizontalDivider(color = colors.hairline)
        Spacer(Modifier.height(16.dp))
        Text(stringResource(R.string.info_title), style = MaterialTheme.typography.titleLarge)
        AboutBlock()
        InfoBlock(R.string.info_data_title, R.string.info_data_local, R.string.info_data_network, R.string.info_data_mlkit)
        InfoBlock(R.string.info_ai_title, R.string.info_ai_recognition, R.string.info_ai_dictionary, R.string.info_ai_local)
        InfoBlock(R.string.info_licenses_title, R.string.info_licenses)
    }
}

/** Version (beta), author, open-source license without warranty, source code, name and logo. */
@Composable
private fun AboutBlock() {
    val context = LocalContext.current
    val links = LocalUriHandler.current
    val version = remember { runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull().orEmpty() }
    InfoBlock(R.string.about_title)
    Text(stringResource(R.string.about_version, version), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 4.dp))
    listOf(R.string.about_copyright, R.string.about_license, R.string.about_warranty, R.string.about_name).forEach {
        Text(stringResource(it), style = MaterialTheme.typography.bodyMedium, color = TrattoTheme.colors.inkMuted, modifier = Modifier.padding(vertical = 4.dp))
    }
    Row {
        TextButton(onClick = { links.openUri(SOURCE_URL) }) { Text(stringResource(R.string.terms_source), color = TrattoTheme.colors.ink) }
        TextButton(onClick = { links.openUri(LICENSE_URL) }) { Text(stringResource(R.string.terms_read_license), color = TrattoTheme.colors.ink) }
    }
}

@Composable
private fun InfoBlock(title: Int, vararg paragraphs: Int) {
    Text(stringResource(title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 16.dp, bottom = 4.dp))
    paragraphs.forEach { paragraph ->
        Text(
            stringResource(paragraph),
            style = MaterialTheme.typography.bodyMedium,
            color = TrattoTheme.colors.inkMuted,
            modifier = Modifier.padding(vertical = 4.dp),
        )
    }
}

/** Optional local AI: requirements, download with progress and fingerprint check, on/off, delete. */
@Composable
private fun LocalAiSection(localAi: LocalAi) {
    val state by localAi.state.collectAsStateWithLifecycle()
    val enabled by localAi.enabled.collectAsStateWithLifecycle()
    var confirm by remember { mutableStateOf(false) }
    val colors = TrattoTheme.colors
    val context = LocalContext.current
    val size = Formatter.formatShortFileSize(context, PinnedModel.SIZE_BYTES)
    Column(Modifier.padding(horizontal = 24.dp, vertical = 16.dp)) {
        HorizontalDivider(color = colors.hairline)
        Spacer(Modifier.height(16.dp))
        Text(stringResource(R.string.ai_title), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.ai_hint), style = MaterialTheme.typography.bodySmall, color = colors.inkMuted)
        Spacer(Modifier.height(8.dp))
        when (val s = state) {
            is LocalAiState.Unsupported -> Text(
                stringResource(if (s.reason == LocalAiState.Unsupported.Reason.MEMORY) R.string.ai_unsupported_memory else R.string.ai_unsupported_processor),
                style = MaterialTheme.typography.bodyMedium,
            )
            LocalAiState.NotDownloaded -> OutlinedButton(onClick = { confirm = true }) { Text(stringResource(R.string.ai_download, size)) }
            is LocalAiState.Downloading -> {
                Text(stringResource(R.string.ai_downloading, (s.progress * 100).toInt()), style = MaterialTheme.typography.bodyMedium)
                LinearProgressIndicator(progress = { s.progress }, modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp), color = colors.ink, trackColor = colors.hairline)
                TextButton(onClick = localAi::cancelDownload) { Text(stringResource(R.string.ai_cancel), color = colors.ink) }
            }
            LocalAiState.Verifying -> Text(stringResource(R.string.ai_verifying), style = MaterialTheme.typography.bodyMedium)
            LocalAiState.Ready -> {
                Text(stringResource(R.string.ai_ready, PinnedModel.NAME), style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = localAi::delete) { Text(stringResource(R.string.ai_delete), color = colors.danger) }
            }
            is LocalAiState.Failed -> {
                Text(
                    stringResource(
                        when (s.reason) {
                            LocalAiState.Failed.Reason.NETWORK -> R.string.ai_failed_network
                            LocalAiState.Failed.Reason.STORAGE -> R.string.ai_failed_storage
                            LocalAiState.Failed.Reason.FINGERPRINT -> R.string.ai_failed_fingerprint
                        },
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.danger,
                )
                OutlinedButton(onClick = localAi::download) { Text(stringResource(R.string.ai_retry)) }
            }
        }
    }
    if (state == LocalAiState.Ready) {
        SwitchRow(R.string.ai_use, R.string.ai_use_hint, enabled, localAi::setEnabled)
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text(stringResource(R.string.ai_download_title)) },
            text = { Text(stringResource(R.string.ai_download_message, PinnedModel.NAME, size, PinnedModel.LICENSE)) },
            confirmButton = {
                TextButton(onClick = { confirm = false; localAi.download() }) { Text(stringResource(R.string.ai_download, size), color = colors.ink) }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text(stringResource(R.string.action_back), color = colors.ink) } },
            containerColor = colors.paperAlt,
            tonalElevation = 0.dp,
        )
    }
}
