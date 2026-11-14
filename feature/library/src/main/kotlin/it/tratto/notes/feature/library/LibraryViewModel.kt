package it.tratto.notes.feature.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import it.tratto.notes.core.data.NotebookRepository
import it.tratto.notes.core.model.Notebook
import it.tratto.notes.core.model.NotebookId
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Cover colors: muted, readable with white serif titles (color is allowed on covers, docs/DESIGN.md). */
val CoverColors = listOf(
    0xFF2F3E5C.toInt(), 0xFF3B5B8C.toInt(), 0xFF4F6F52.toInt(), 0xFF7A4B2A.toInt(),
    0xFF8C3B3B.toInt(), 0xFF6B3FA0.toInt(), 0xFF5F5E5A.toInt(), 0xFF1A1A1A.toInt(),
)

@HiltViewModel
class LibraryViewModel @Inject constructor(private val repository: NotebookRepository) : ViewModel() {

    val notebooks: StateFlow<List<Notebook>?> =
        repository.observeNotebooks().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val trash: StateFlow<List<Notebook>> =
        repository.observeTrash().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun create(title: String, coverArgb: Int, onCreated: (NotebookId) -> Unit) = viewModelScope.launch {
        onCreated(repository.create(title.trim(), coverArgb))
    }

    fun rename(id: NotebookId, title: String) = launch { repository.rename(id, title.trim()) }
    fun setCover(id: NotebookId, argb: Int) = launch { repository.setCover(id, argb) }
    fun move(id: NotebookId, delta: Int) = launch { repository.move(id, delta) }
    fun moveToTrash(id: NotebookId) = launch { repository.moveToTrash(id) }
    fun restore(id: NotebookId) = launch { repository.restore(id) }
    fun deleteForever(id: NotebookId) = launch { repository.deleteForever(id) }
    fun emptyTrash() = launch { repository.emptyTrash() }

    private fun launch(block: suspend () -> Unit) {
        viewModelScope.launch { block() }
    }
}
