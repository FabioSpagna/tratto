package it.tratto.notes

import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeTestRule

/**
 * Waits until a node with [text] exists, tolerating moments with no Compose hierarchy.
 * Lenovo ZUI relaunches the activity several times right after launch (wm_relaunch_resume_activity),
 * and querying during a relaunch throws "No compose hierarchies found" instead of waiting.
 */
fun ComposeTestRule.waitForText(text: String, timeoutMillis: Long = 10_000) {
    waitUntil(timeoutMillis) {
        runCatching { onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }.getOrDefault(false)
    }
}
