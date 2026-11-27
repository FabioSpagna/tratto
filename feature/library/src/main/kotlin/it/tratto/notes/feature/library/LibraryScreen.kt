package it.tratto.notes.feature.library

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.foundation.Image
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import it.tratto.notes.core.designsystem.R as DesignR
import it.tratto.notes.core.designsystem.theme.TrattoTheme
import it.tratto.notes.core.model.Notebook
import java.text.DateFormat
import java.util.Date

/** Notebook library (docs/DESIGN.md → Libreria): covers in a grid, serif titles, date in inkMuted. */
@Composable
fun LibraryScreen(
    onOpenNotebook: (notebookKey: String) -> Unit,
    onOpenTrash: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenSearch: () -> Unit,
    viewModel: LibraryViewModel = hiltViewModel(),
) {
    val notebooks by viewModel.notebooks.collectAsStateWithLifecycle()
    val previews by viewModel.previews.collectAsStateWithLifecycle()
    var dialog by rememberSaveable { mutableStateOf<NotebookDialogMode?>(null) }
    val colors = TrattoTheme.colors

    Surface(Modifier.fillMaxSize(), color = colors.paper) {
        Column(Modifier.safeDrawingPadding()) {
            Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 8.dp, top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.library_title), style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
                OutlinedButton(onClick = { dialog = NotebookDialogMode.Create }, border = BorderStroke(1.dp, colors.ink)) {
                    Text(stringResource(R.string.notebook_new))
                }
                IconButton(onClick = onOpenSearch) {
                    Icon(painterResource(DesignR.drawable.ic_search), stringResource(R.string.search), tint = colors.ink)
                }
                IconButton(onClick = onOpenTrash) {
                    Icon(painterResource(DesignR.drawable.ic_trash), stringResource(R.string.trash_title), tint = colors.ink)
                }
                IconButton(onClick = onOpenSettings) {
                    Icon(painterResource(DesignR.drawable.ic_settings), stringResource(R.string.settings), tint = colors.ink)
                }
            }
            val list = notebooks
            when {
                list == null -> Unit
                list.isEmpty() -> EmptyLibrary()
                else -> LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 168.dp),
                    contentPadding = PaddingValues(24.dp),
                    horizontalArrangement = Arrangement.spacedBy(24.dp),
                    verticalArrangement = Arrangement.spacedBy(28.dp),
                ) {
                    items(list, key = { it.id.value }) { notebook ->
                        NotebookCard(
                            notebook = notebook,
                            preview = previews[notebook.id],
                            onOpen = { onOpenNotebook(notebook.id.value.toString()) },
                            onRename = { dialog = NotebookDialogMode.Rename(notebook.id.value.toString(), notebook.title, notebook.coverArgb) },
                            onMove = { delta -> viewModel.move(notebook.id, delta) },
                            onTrash = { viewModel.moveToTrash(notebook.id) },
                        )
                    }
                }
            }
        }
    }

    dialog?.let { mode ->
        NotebookDialog(
            mode = mode,
            onDismiss = { dialog = null },
            onConfirm = { title, cover ->
                dialog = null
                when (mode) {
                    NotebookDialogMode.Create -> viewModel.create(title, cover) { onOpenNotebook(it.value.toString()) }
                    is NotebookDialogMode.Rename -> {
                        val id = it.tratto.notes.core.model.NotebookId(java.util.UUID.fromString(mode.key))
                        viewModel.rename(id, title)
                        viewModel.setCover(id, cover)
                    }
                }
            },
        )
    }
}

@Composable
private fun EmptyLibrary() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(stringResource(R.string.library_empty), style = MaterialTheme.typography.bodyLarge, color = TrattoTheme.colors.inkMuted)
    }
}

@Composable
private fun NotebookCard(
    notebook: Notebook,
    preview: ImageBitmap?,
    onOpen: () -> Unit,
    onRename: () -> Unit,
    onMove: (Int) -> Unit,
    onTrash: () -> Unit,
) {
    val colors = TrattoTheme.colors
    var menu by remember { mutableStateOf(false) }
    val locale = LocalConfiguration.current.locales[0]
    val date = remember(notebook.updatedAtMillis, locale) {
        DateFormat.getDateInstance(DateFormat.MEDIUM, locale).format(Date(notebook.updatedAtMillis))
    }
    Column {
        // The first page when it has something on it, with a strip of the cover color on the spine; else the cover.
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(0.707f)
                .clip(RoundedCornerShape(4.dp))
                .background(Color(notebook.coverArgb))
                .border(1.dp, colors.hairline, RoundedCornerShape(4.dp))
                .clickable(onClickLabel = stringResource(R.string.notebook_open), onClick = onOpen),
        ) {
            if (preview != null) {
                Image(
                    bitmap = preview,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().padding(start = 6.dp),
                )
            }
        }
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f).padding(top = 8.dp)) {
                Text(notebook.title, style = MaterialTheme.typography.titleMedium.copy(fontFamily = MaterialTheme.typography.titleLarge.fontFamily), maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    pluralStringResource(R.plurals.notebook_pages, notebook.pageCount, notebook.pageCount) + " · " + date,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.inkMuted,
                )
            }
            Box {
                IconButton(onClick = { menu = true }) {
                    Icon(painterResource(DesignR.drawable.ic_more), stringResource(R.string.notebook_options, notebook.title), tint = colors.inkMuted)
                }
                DropdownMenu(
                    expanded = menu,
                    onDismissRequest = { menu = false },
                    containerColor = colors.paperAlt,
                    tonalElevation = 0.dp,
                    shadowElevation = 0.dp,
                    border = BorderStroke(1.dp, colors.hairline),
                ) {
                    DropdownMenuItem(text = { Text(stringResource(R.string.notebook_edit)) }, onClick = { menu = false; onRename() })
                    DropdownMenuItem(text = { Text(stringResource(R.string.notebook_move_earlier)) }, onClick = { menu = false; onMove(-1) })
                    DropdownMenuItem(text = { Text(stringResource(R.string.notebook_move_later)) }, onClick = { menu = false; onMove(+1) })
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.notebook_to_trash), color = colors.danger) },
                        onClick = { menu = false; onTrash() },
                    )
                }
            }
        }
    }
}
