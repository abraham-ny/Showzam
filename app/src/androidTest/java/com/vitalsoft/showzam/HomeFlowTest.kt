package com.vitalsoft.showzam

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Rule
import org.junit.Test

class HomeFlowTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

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
