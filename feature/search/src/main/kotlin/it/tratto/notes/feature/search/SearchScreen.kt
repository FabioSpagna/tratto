package it.tratto.notes.feature.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import it.tratto.notes.core.data.RecognitionIndexRepository
import it.tratto.notes.core.data.SearchResult
import it.tratto.notes.core.designsystem.R as DesignR
import it.tratto.notes.core.designsystem.theme.TrattoTheme
import javax.inject.Inject
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn

/** Where a result is: the editor scrolls there and highlights [bounds] (page coordinates). */
data class SearchTarget(val notebookKey: String, val pageIndex: Int, val bounds: List<Float>)

@OptIn(FlowPreview::class, kotlinx.coroutines.ExperimentalCoroutinesApi::class)
@HiltViewModel
class SearchViewModel @Inject constructor(private val index: RecognitionIndexRepository) : ViewModel() {
    val query = MutableStateFlow("")

    val results: StateFlow<List<SearchResult>?> = query
        .debounce(DEBOUNCE_MS)
        .mapLatest { text -> if (text.isBlank()) null else index.search(text) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private companion object {
        const val DEBOUNCE_MS = 250L
    }
}

@Composable
fun SearchScreen(onBack: () -> Unit, onOpen: (SearchTarget) -> Unit, viewModel: SearchViewModel = hiltViewModel()) {
    val query by viewModel.query.collectAsStateWithLifecycle()
    val results by viewModel.results.collectAsStateWithLifecycle()
    val colors = TrattoTheme.colors
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }

    Surface(Modifier.fillMaxSize(), color = colors.paper) {
        Column(Modifier.safeDrawingPadding()) {
            Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(painterResource(DesignR.drawable.ic_arrow_back), stringResource(R.string.action_back), tint = colors.ink)
                }
                OutlinedTextField(
                    value = query,
                    onValueChange = { viewModel.query.value = it },
                    placeholder = { Text(stringResource(R.string.search_hint)) },
                    singleLine = true,
                    modifier = Modifier.weight(1f).padding(end = 16.dp).focusRequester(focus),
                )
            }
            val list = results
            when {
                list == null -> Text(
                    stringResource(R.string.search_tip),
                    color = colors.inkMuted,
                    modifier = Modifier.padding(24.dp),
                )
                list.isEmpty() -> Text(stringResource(R.string.search_empty), color = colors.inkMuted, modifier = Modifier.padding(24.dp))
                else -> LazyColumn {
                    items(list) { result -> ResultRow(result, onClick = { onOpen(result.toTarget()) }) }
                }
            }
        }
    }
}

@Composable
private fun ResultRow(result: SearchResult, onClick: () -> Unit) {
    val colors = TrattoTheme.colors
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 24.dp, vertical = 12.dp)) {
        Text(result.segment.text, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(
            stringResource(R.string.search_result_location, result.notebookTitle, result.pageIndex + 1),
            style = MaterialTheme.typography.bodySmall,
            color = colors.inkMuted,
        )
    }
    HorizontalDivider(color = colors.hairline)
}

private fun SearchResult.toTarget() = SearchTarget(
    notebookKey = notebookId.value.toString(),
    pageIndex = pageIndex,
    bounds = segment.bounds.let { listOf(it.minX, it.minY, it.maxX, it.maxY) },
)
