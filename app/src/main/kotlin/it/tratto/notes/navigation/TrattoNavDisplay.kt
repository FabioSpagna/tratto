package it.tratto.notes.navigation

import androidx.compose.runtime.Composable
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import it.tratto.notes.feature.editor.ui.EditorScreen
import it.tratto.notes.home.HomeScreen
import kotlinx.serialization.Serializable

/** Start destination. Replaced by the notebook library in phase 2. */
@Serializable
data object HomeRoute : NavKey

/** Page editor of the in-memory test notebook (phase 1). */
@Serializable
data object EditorRoute : NavKey

/**
 * App navigation (Navigation 3): the back stack is saveable and survives rotation and process death;
 * each entry gets its own ViewModelStore, so screen ViewModels are cleared when the screen is popped.
 */
@Composable
fun TrattoNavDisplay() {
    val backStack = rememberNavBackStack(HomeRoute)
    NavDisplay(
        backStack = backStack,
        onBack = { backStack.removeLastOrNull() },
        entryDecorators = listOf(
            rememberSaveableStateHolderNavEntryDecorator(),
            rememberViewModelStoreNavEntryDecorator(),
        ),
        entryProvider = entryProvider {
            entry<HomeRoute> { HomeScreen(onOpenNotebook = { backStack.add(EditorRoute) }) }
            entry<EditorRoute> { EditorScreen(onBack = { backStack.removeLastOrNull() }) }
        },
    )
}
