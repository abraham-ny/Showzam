package com.vitalsoft.showzam

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Rule
import org.junit.rules.ExternalResource
import org.junit.Test

class HomeFlowTest {
    /** Skips the first-run screens before the activity starts. */
    @get:Rule(order = 0) val onboarded = object : ExternalResource() {
        override fun before() {
            val app = InstrumentationRegistry.getInstrumentation().targetContext.container
            app.settings.update { it.copy(onboarded = true) }
        }
    }

    @get:Rule(order = 1) val compose = createAndroidComposeRule<MainActivity>()

    @Test fun settingsOpens() {
        compose.onNodeWithText("Settings").performClick()
        compose.onNodeWithText("Appearance").assertExists()
    }

    @Test fun homeOffersListenAndTyping() {
        compose.onNodeWithContentDescription("Listen").assertExists()
        compose.onNodeWithText("Type a line").performClick()
        compose.onNodeWithText("Dialogue, one line per row").assertExists()
    }

    @Test fun historyStartsEmpty() {
        compose.onNodeWithText("History").performClick()
        compose.onNodeWithText("No discoveries yet.").assertExists()
    }
}
