package it.tratto.notes

import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The Navigation 3 back stack is saved in the instance state: recreation (rotation, night-mode switch, and the
 * save/restore half of process death) must restore the start destination without crashing on key serialization.
 */
@RunWith(AndroidJUnit4::class)
class NavigationStateTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    private fun assertHomeShown() {
        composeRule.waitForText(composeRule.activity.getString(it.tratto.notes.feature.library.R.string.library_title))
    }

    @Test
    fun recreate_restoresHome() {
        composeRule.activityRule.scenario.recreate()
        assertHomeShown()
    }

    @Test
    fun stopAndRecreate_restoresHome() {
        composeRule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        composeRule.activityRule.scenario.recreate()
        composeRule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        assertHomeShown()
    }
}
