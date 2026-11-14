package it.tratto.notes.navigation

import androidx.compose.runtime.Composable
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import it.tratto.notes.feature.editor.ui.EditorScreen
import it.tratto.notes.feature.library.LibraryScreen
import it.tratto.notes.feature.library.TrashScreen
import it.tratto.notes.feature.search.SearchScreen
import it.tratto.notes.feature.settings.SettingsScreen
import kotlinx.serialization.Serializable

@Serializable
data object LibraryRoute : NavKey

@Serializable
data class EditorRoute(val notebookKey: String, val focusPage: Int = -1, val focusBounds: List<Float>? = null) : NavKey

@Serializable
data object TrashRoute : NavKey

@Serializable
data object SettingsRoute : NavKey

@Serializable
data object SearchRoute : NavKey

/**
 * App navigation (Navigation 3): the back stack is saveable and survives rotation and process death;
 * each entry gets its own ViewModelStore, so screen ViewModels are cleared when the screen is popped.
 */
@Composable
fun TrattoNavDisplay() {
    val backStack = rememberNavBackStack(LibraryRoute)
    NavDisplay(
        backStack = backStack,
        onBack = { backStack.removeLastOrNull() },
        entryDecorators = listOf(
            rememberSaveableStateHolderNavEntryDecorator(),
            rememberViewModelStoreNavEntryDecorator(),
        ),
        entryProvider = entryProvider {
            entry<LibraryRoute> {
                LibraryScreen(
                    onOpenNotebook = { key -> backStack.add(EditorRoute(key)) },
                    onOpenTrash = { backStack.add(TrashRoute) },
                    onOpenSettings = { backStack.add(SettingsRoute) },
                    onOpenSearch = { backStack.add(SearchRoute) },
                )
            }
            entry<EditorRoute> { route ->
                EditorScreen(
                    notebookKey = route.notebookKey,
                    onBack = { backStack.removeLastOrNull() },
                    focusPage = route.focusPage,
                    focusBounds = route.focusBounds,
                )
            }
            entry<TrashRoute> { TrashScreen(onBack = { backStack.removeLastOrNull() }) }
            entry<SettingsRoute> { SettingsScreen(onBack = { backStack.removeLastOrNull() }) }
            entry<SearchRoute> {
                SearchScreen(
                    onBack = { backStack.removeLastOrNull() },
                    onOpen = { target -> backStack.add(EditorRoute(target.notebookKey, target.pageIndex, target.bounds)) },
                )
            }
        },
    )
}
