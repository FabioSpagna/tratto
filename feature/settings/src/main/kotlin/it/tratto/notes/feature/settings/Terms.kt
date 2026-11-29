package it.tratto.notes.feature.settings

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import it.tratto.notes.core.designsystem.theme.TrattoTheme

/** Where the source code and the license are published. */
internal const val SOURCE_URL = "https://github.com/FabioSpagna/tratto"
internal const val LICENSE_URL = "https://www.gnu.org/licenses/gpl-3.0.html"

/**
 * The first-start notice: Tratto is open source (GPL-3.0), it is a beta, it comes without warranty, the data stays
 * on the device. Writing starts only after "Accept"; "Close" leaves the app.
 */
@Composable
internal fun TermsScreen(onAccept: () -> Unit) {
    val colors = TrattoTheme.colors
    val activity = LocalActivity.current
    val links = LocalUriHandler.current
    Surface(Modifier.fillMaxSize(), color = colors.paper) {
        Column(
            Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(Modifier.widthIn(max = 600.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(stringResource(R.string.terms_title), style = MaterialTheme.typography.headlineMedium, modifier = Modifier.semantics { heading() })
                listOf(R.string.terms_open_source, R.string.terms_beta, R.string.terms_warranty, R.string.terms_data, R.string.terms_name).forEach {
                    Text(stringResource(it), style = MaterialTheme.typography.bodyLarge)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { links.openUri(LICENSE_URL) }) { Text(stringResource(R.string.terms_read_license), color = colors.inkMuted) }
                    TextButton(onClick = { links.openUri(SOURCE_URL) }) { Text(stringResource(R.string.terms_source), color = colors.inkMuted) }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { activity?.finish() }) { Text(stringResource(R.string.terms_close), color = colors.inkMuted) }
                    Spacer(Modifier.weight(1f))
                    OutlinedButton(onClick = onAccept) { Text(stringResource(R.string.terms_accept), color = colors.ink) }
                }
            }
        }
    }
}
