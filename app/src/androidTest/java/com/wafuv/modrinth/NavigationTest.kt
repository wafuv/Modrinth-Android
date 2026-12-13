package com.wafuv.modrinth

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NavigationTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun opensLibraryAndDisplaysLocalTools() {
        compose.onAllNodesWithText("Library")[0].performClick()
        compose.onNodeWithText("Tools").performClick()
        compose.onNodeWithText("Open .mrpack").assertIsDisplayed()
    }

    @Test
    fun opensSearchFilterSheet() {
        compose.onNodeWithText("Filters").performClick()
        compose.onNodeWithText("Done").assertExists()
    }
}
