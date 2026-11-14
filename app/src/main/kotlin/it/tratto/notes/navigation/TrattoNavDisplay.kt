package it.tratto.notes.navigation

import androidx.compose.runtime.Composable
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.ui.NavDisplay
import it.tratto.notes.home.HomeScreen
import kotlinx.serialization.Serializable

/** Start destination. Replaced by the notebook library in phase 2. */
@Serializable
data object HomeRoute : NavKey

/** App navigation (Navigation 3): the back stack is saveable and survives rotation and process death. */
@Composable
fun TrattoNavDisplay() {
    val backStack = rememberNavBackStack(HomeRoute)
    NavDisplay(
        backStack = backStack,
        onBack = { backStack.removeLastOrNull() },
        entryProvider = entryProvider {
            entry<HomeRoute> { HomeScreen() }
        },
    )
}
