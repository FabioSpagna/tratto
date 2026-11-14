package it.tratto.notes.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import it.tratto.notes.R
import it.tratto.notes.core.designsystem.theme.TrattoTheme

/** Placeholder until the notebook library (phase 2): opens the in-memory test notebook. */
@Composable
fun HomeScreen(onOpenNotebook: () -> Unit, modifier: Modifier = Modifier) {
    Surface(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .safeDrawingPadding()
                .padding(32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = stringResource(R.string.app_name),
                style = MaterialTheme.typography.displayMedium,
            )
            HorizontalDivider(
                modifier = Modifier.padding(vertical = 16.dp).width(96.dp),
                thickness = 1.dp,
                color = TrattoTheme.colors.hairline,
            )
            Text(
                text = stringResource(R.string.home_placeholder),
                style = MaterialTheme.typography.bodyLarge,
                color = TrattoTheme.colors.inkMuted,
            )
            OutlinedButton(
                onClick = onOpenNotebook,
                modifier = Modifier.padding(top = 32.dp),
                border = BorderStroke(1.dp, TrattoTheme.colors.ink),
            ) {
                Text(stringResource(R.string.home_open_test_notebook))
            }
        }
    }
}

@Preview(name = "Chiaro", widthDp = 1280, heightDp = 800)
@Composable
private fun HomeScreenLightPreview() {
    TrattoTheme(darkTheme = false) { HomeScreen(onOpenNotebook = {}) }
}

@Preview(name = "Carta notte", widthDp = 800, heightDp = 1280)
@Composable
private fun HomeScreenDarkPreview() {
    TrattoTheme(darkTheme = true) { HomeScreen(onOpenNotebook = {}) }
}
