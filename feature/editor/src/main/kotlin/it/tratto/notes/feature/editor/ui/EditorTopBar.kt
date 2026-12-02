package it.tratto.notes.feature.editor.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import it.tratto.notes.core.designsystem.theme.TrattoTheme
import it.tratto.notes.core.model.PageBackground
import it.tratto.notes.feature.editor.ExportKind
import it.tratto.notes.feature.editor.R
import it.tratto.notes.core.designsystem.R as DesignR

/** Actions on the page currently in view. */
internal interface PageActions {
    fun setBackground(background: PageBackground)
    fun addPageAfter()
    fun movePage(delta: Int)
    fun deletePage()
    fun export(kind: ExportKind)
}

private val backgroundLabels = listOf(
    PageBackground.BLANK to R.string.paper_blank,
    PageBackground.LINED to R.string.paper_lined,
    PageBackground.GRID to R.string.paper_grid,
    PageBackground.DOTTED to R.string.paper_dotted,
)

/** One slim top bar: back, notebook name, the tools ([tools] slot), model status, page number, page menu. */
@Composable
internal fun EditorTopBar(
    title: String,
    pageNumber: Int,
    pageCount: Int,
    currentBackground: PageBackground?,
    actions: PageActions,
    modelLabel: String,
    /** The model is missing: the label is an action (download), shown in full ink instead of muted. */
    modelNeedsAction: Boolean,
    autoConvert: Boolean,
    onToggleAutoConvert: () -> Unit,
    onModelClick: () -> Unit,
    onBack: () -> Unit,
    tools: @Composable () -> Unit,
) {
    val colors = TrattoTheme.colors
    var menuOpen by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.paper)
            .statusBarsPadding()
            .height(56.dp)
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack) {
            Icon(painterResource(DesignR.drawable.ic_arrow_back), stringResource(R.string.action_back), tint = colors.ink)
        }
        Spacer(Modifier.width(4.dp))
        Text(
            title,
            style = MaterialTheme.typography.titleLarge,
            color = colors.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(end = 8.dp),
        )
        tools()
        Spacer(Modifier.width(8.dp))
        TextButton(onClick = onModelClick) {
            Text(
                modelLabel,
                style = MaterialTheme.typography.labelMedium,
                color = if (modelNeedsAction) colors.ink else colors.inkMuted,
            )
        }
        Text(
            text = stringResource(R.string.editor_page_indicator, pageNumber, pageCount),
            style = MaterialTheme.typography.labelLarge,
            color = colors.inkMuted,
        )
        Box {
            IconButton(onClick = { menuOpen = true }) {
                Icon(painterResource(DesignR.drawable.ic_more), stringResource(R.string.page_menu), tint = colors.ink)
            }
            DropdownMenu(
                expanded = menuOpen,
                onDismissRequest = { menuOpen = false },
                containerColor = colors.paperAlt,
                tonalElevation = 0.dp,
                shadowElevation = 0.dp,
                border = BorderStroke(1.dp, colors.hairline),
            ) {
                Text(
                    stringResource(R.string.paper_type),
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.inkMuted,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
                backgroundLabels.forEach { (background, label) ->
                    DropdownMenuItem(
                        text = { Text(stringResource(label)) },
                        leadingIcon = {
                            RadioButton(
                                selected = background == currentBackground,
                                onClick = null,
                                colors = RadioButtonDefaults.colors(selectedColor = colors.ink, unselectedColor = colors.inkMuted),
                            )
                        },
                        onClick = { actions.setBackground(background) },
                    )
                }
                HorizontalDivider(color = colors.hairline)
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.auto_convert)) },
                    trailingIcon = { Text(if (autoConvert) "✓" else "", color = colors.ink) },
                    onClick = { onToggleAutoConvert(); menuOpen = false },
                )
                HorizontalDivider(color = colors.hairline)
                MenuAction(R.string.page_add_after) { actions.addPageAfter(); menuOpen = false }
                MenuAction(R.string.page_move_up) { actions.movePage(-1); menuOpen = false }
                MenuAction(R.string.page_move_down) { actions.movePage(+1); menuOpen = false }
                MenuAction(R.string.page_delete, enabled = pageCount > 1) { actions.deletePage(); menuOpen = false }
                HorizontalDivider(color = colors.hairline)
                MenuAction(R.string.export_page_pdf) { actions.export(ExportKind.PAGE_PDF); menuOpen = false }
                MenuAction(R.string.export_notebook_pdf) { actions.export(ExportKind.NOTEBOOK_PDF); menuOpen = false }
                MenuAction(R.string.export_text) { actions.export(ExportKind.TEXT); menuOpen = false }
            }
        }
    }
}

@Composable
private fun MenuAction(label: Int, enabled: Boolean = true, onClick: () -> Unit) {
    DropdownMenuItem(text = { Text(stringResource(label)) }, onClick = onClick, enabled = enabled)
}
