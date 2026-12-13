package com.wafuv.modrinth

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertTrue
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

    @Test
    fun switchesTabsAndReturnsToDiscoverOnSystemBack() {
        compose.onNodeWithText("Settings").performClick()
        compose.onNodeWithText("About the app").assertExists()
        compose.onNodeWithText("Library").performClick()
        compose.onNodeWithText("Tools").assertIsDisplayed()
        compose.onNodeWithText("About the app").assertDoesNotExist()

        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }

        compose.onNodeWithText("Filters").assertIsDisplayed()
        compose.onNodeWithText("Tools").assertDoesNotExist()
    }

    @Test
    fun backButtonIsBelowStatusBarAndRespondsToTouch() {
        compose.onNodeWithText("Settings").performClick()
        compose.onNodeWithText("Modrinth News").performScrollTo().performClick()

        val back = compose.onNodeWithText("‹  Back")
        val topInset = compose.runOnIdle {
            checkNotNull(ViewCompat.getRootWindowInsets(compose.activity.window.decorView))
                .getInsets(WindowInsetsCompat.Type.statusBars() or WindowInsetsCompat.Type.displayCutout()).top
        }
        assertTrue("Back overlaps the system UI", back.fetchSemanticsNode().boundsInWindow.top >= topInset)
        back.performTouchInput { click() }

        back.assertDoesNotExist()
        compose.onNodeWithText("About the app").assertExists()
    }
}
