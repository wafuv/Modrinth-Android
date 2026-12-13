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
        compose.onAllNodes(hasText("Library") or hasText("Библиотека"))[0].performClick()
        compose.onNode(hasText("Tools") or hasText("Инструменты")).performClick()
        compose.onNode(hasText("Open .mrpack") or hasText("Открыть .mrpack")).assertIsDisplayed()
    }

    @Test
    fun opensSearchFilterSheet() {
        compose.onNode(hasText("Filters") or hasText("Фильтры")).performClick()
        compose.onNode(hasText("Done") or hasText("Готово")).assertExists()
    }
}
