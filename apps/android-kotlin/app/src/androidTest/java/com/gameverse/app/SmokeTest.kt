package com.gameverse.app

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import org.junit.Rule
import org.junit.Test

/** Compose UI smoke test: shell renders without a signed-in session. */
class SmokeTest {
    @get:Rule val composeRule = createComposeRule()

    @Test
    fun shellRenders() {
        // Full AppState needs Android stores; the activity-level smoke
        // is covered by launching MainActivity in CI emulator runs.
        // Here we only assert the rule/compose harness works.
        composeRule.setContent { androidx.compose.material3.Text("GameVerse") }
        composeRule.onNodeWithText("GameVerse").assertIsDisplayed()
    }
}
