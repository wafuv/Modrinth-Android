package com.wafuv.modrinth

import android.content.Intent
import android.net.Uri
import androidx.annotation.StringRes
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.core.app.LocaleManagerCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.wafuv.modrinth.data.CachedResponse
import com.wafuv.modrinth.work.Workers
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NavigationTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    private fun text(@StringRes id: Int) = compose.activity.getString(id)

    @Test
    fun opensLibraryAndDisplaysLocalTools() {
        compose.onAllNodesWithText(text(R.string.nav_library))[0].performClick()
        compose.onNodeWithText(text(R.string.library_tools)).performClick()
        compose.onNodeWithText(text(R.string.library_open_mrpack)).assertIsDisplayed()
    }

    @Test
    fun opensSearchFilterSheet() {
        compose.onNodeWithText(text(R.string.filters)).performClick()
        compose.onNodeWithText(text(R.string.action_done)).assertExists()
    }

    @Test
    fun changesOnlyTheAppLanguageAndKeepsItAfterRecreation() {
        val context = compose.activity.applicationContext
        val systemLocales = LocaleManagerCompat.getSystemLocales(context)
        val previousLocales = AppCompatDelegate.getApplicationLocales()
        try {
            compose.onNodeWithText(text(R.string.nav_settings)).performClick()
            compose.onNodeWithText(text(R.string.settings_app_language)).performClick()
            compose.onNodeWithTag("app-language-options").performScrollToNode(hasText("Русский"))
            compose.onNodeWithText("Русский").performClick()

            val russianLabel = "Язык приложения"
            compose.waitUntil(10_000) { compose.onAllNodesWithText(russianLabel).fetchSemanticsNodes().isNotEmpty() }
            assertEquals("ru", AppCompatDelegate.getApplicationLocales().toLanguageTags())
            assertEquals(systemLocales, LocaleManagerCompat.getSystemLocales(context))

            compose.activityRule.scenario.recreate()
            assertEquals("ru", AppCompatDelegate.getApplicationLocales().toLanguageTags())
            compose.onNodeWithText(russianLabel).assertIsDisplayed().performClick()
            compose.onNodeWithTag("app-language-options").performScrollToNode(hasText("Язык системы"))
            compose.onNodeWithText("Язык системы").performClick()
            assertTrue(AppCompatDelegate.getApplicationLocales().isEmpty)
            assertEquals(systemLocales, LocaleManagerCompat.getSystemLocales(context))
        } finally {
            if (AppCompatDelegate.getApplicationLocales() != previousLocales) {
                InstrumentationRegistry.getInstrumentation().runOnMainSync {
                    AppCompatDelegate.setApplicationLocales(previousLocales)
                }
            }
        }
    }

    @Test
    fun projectPagePutsSecondaryActionsInOverflowMenu() {
        val activity = compose.activity
        val services = EntryPointAccessors.fromApplication(activity.applicationContext, Workers::class.java)
        runBlocking {
            services.local().cache(CachedResponse(
                "v2/project/overflow-test{}",
                """{"id":"overflow-test","slug":"overflow-test","title":"Overflow test"}""",
                System.currentTimeMillis(),
            ))
        }
        val originalIntent = activity.intent
        try {
            compose.runOnIdle {
                InstrumentationRegistry.getInstrumentation().callActivityOnNewIntent(
                    activity,
                    Intent(Intent.ACTION_VIEW, Uri.parse("https://modrinth.com/mod/overflow-test")),
                )
            }
            val more = text(R.string.project_more_actions)
            compose.waitUntil(5_000) { compose.onAllNodesWithContentDescription(more).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText(text(R.string.action_download)).assertIsDisplayed()
            compose.onNodeWithText(text(R.string.project_save)).assertIsDisplayed()
            compose.onNodeWithText(text(R.string.action_share)).assertDoesNotExist()
            compose.onNodeWithContentDescription(more).performClick()
            compose.onNodeWithText(text(R.string.action_share)).assertIsDisplayed()
            compose.onNodeWithText(text(R.string.project_qr)).performClick()
            compose.onNodeWithText(text(R.string.qr_title)).assertIsDisplayed()
            compose.onNodeWithText(text(R.string.action_done)).performClick()
        } finally {
            // ActivityScenario identifies its activity by the intent it launched with.
            InstrumentationRegistry.getInstrumentation().runOnMainSync { activity.intent = originalIntent }
        }
    }

    @Test
    fun switchesTabsAndReturnsToDiscoverOnSystemBack() {
        compose.onNodeWithText(text(R.string.nav_settings)).performClick()
        compose.onNodeWithText(text(R.string.settings_about)).assertExists()
        compose.onNodeWithText(text(R.string.nav_library)).performClick()
        compose.onNodeWithText(text(R.string.library_tools)).assertIsDisplayed()
        compose.onNodeWithText(text(R.string.settings_about)).assertDoesNotExist()

        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }

        compose.onNodeWithText(text(R.string.filters)).assertIsDisplayed()
        compose.onNodeWithText(text(R.string.library_tools)).assertDoesNotExist()
    }

    @Test
    fun backButtonIsBelowStatusBarAndRespondsToTouch() {
        compose.onNodeWithText(text(R.string.nav_settings)).performClick()
        compose.onNodeWithText(text(R.string.news_title)).performScrollTo().performClick()

        val back = compose.onNodeWithText("‹  " + text(R.string.action_back))
        val topInset = compose.runOnIdle {
            checkNotNull(ViewCompat.getRootWindowInsets(compose.activity.window.decorView))
                .getInsets(WindowInsetsCompat.Type.statusBars() or WindowInsetsCompat.Type.displayCutout()).top
        }
        assertTrue("Back overlaps the system UI", back.fetchSemanticsNode().boundsInWindow.top >= topInset)
        back.performTouchInput { click() }

        back.assertDoesNotExist()
        compose.onNodeWithText(text(R.string.settings_about)).assertExists()
    }
}
