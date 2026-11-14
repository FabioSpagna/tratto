package it.tratto.notes.feature.editor.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import it.tratto.notes.core.designsystem.theme.TrattoTheme
import it.tratto.notes.feature.editor.R

/** Minimal, semi-transparent top bar: back, notebook name, page number. */
@Composable
internal fun EditorTopBar(pageNumber: Int, pageCount: Int, onBack: () -> Unit) {
    val colors = TrattoTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.paper.copy(alpha = 0.9f))
            .statusBarsPadding()
            .height(56.dp)
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack) {
            Icon(painterResource(R.drawable.ic_arrow_back), stringResource(R.string.action_back), tint = colors.ink)
        }
        Spacer(Modifier.width(4.dp))
        Text(
            text = stringResource(R.string.editor_test_notebook),
            style = MaterialTheme.typography.titleLarge,
            color = colors.ink,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = stringResource(R.string.editor_page_indicator, pageNumber, pageCount),
            style = MaterialTheme.typography.labelLarge,
            color = colors.inkMuted,
            modifier = Modifier.padding(end = 16.dp),
        )
    }
}
