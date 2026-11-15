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
import it.tratto.notes.core.data.PaperTheme
import it.tratto.notes.core.designsystem.R as DesignR
import it.tratto.notes.core.designsystem.theme.TrattoTheme
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(private val settings: AppSettings) : ViewModel() {
    val paperTheme = settings.paperTheme
    val autoConvert = settings.autoConvert
    val strikeToErase = settings.strikeToErase
    fun setStrikeToErase(enabled: Boolean) = settings.setStrikeToErase(enabled)
    fun setPaperTheme(theme: PaperTheme) = settings.setPaperTheme(theme)
    fun setAutoConvert(enabled: Boolean) = settings.setAutoConvert(enabled)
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
    val colors = TrattoTheme.colors
    Surface(Modifier.fillMaxSize(), color = colors.paper) {
        Column(Modifier.safeDrawingPadding().verticalScroll(rememberScrollState())) {
            Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(painterResource(DesignR.drawable.ic_arrow_back), stringResource(R.string.action_back), tint = colors.ink)
                }
                Text(stringResource(R.string.settings_title), style = MaterialTheme.typography.headlineSmall)
            }
            Column(Modifier.padding(horizontal = 24.dp, vertical = 8.dp).selectableGroup()) {
                Text(stringResource(R.string.settings_paper), style = MaterialTheme.typography.titleMedium)
                paperOptions.forEach { (theme, label) ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .selectable(selected = paper == theme, role = Role.RadioButton, onClick = { viewModel.setPaperTheme(theme) }),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = paper == theme,
                            onClick = null,
                            colors = RadioButtonDefaults.colors(selectedColor = colors.ink, unselectedColor = colors.inkMuted),
                        )
                        Text(stringResource(label), modifier = Modifier.padding(start = 12.dp))
                    }
                }
                Text(stringResource(R.string.settings_paper_hint), style = MaterialTheme.typography.bodySmall, color = colors.inkMuted)
            }
            SwitchRow(R.string.settings_auto_convert, R.string.settings_auto_convert_hint, autoConvert, viewModel::setAutoConvert)
            SwitchRow(R.string.settings_strike, R.string.settings_strike_hint, strike, viewModel::setStrikeToErase)
            InfoSection()
        }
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
        InfoBlock(R.string.info_data_title, R.string.info_data_local, R.string.info_data_network, R.string.info_data_mlkit)
        InfoBlock(R.string.info_ai_title, R.string.info_ai_recognition, R.string.info_ai_dictionary, R.string.info_ai_local)
        InfoBlock(R.string.info_licenses_title, R.string.info_licenses)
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
