package com.sonara.app

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.sonara.app.ui.MainActivity
import org.junit.Rule
import org.junit.Test

class SoundPanelTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun openBackupAndDiagnostics() {
        compose.openTab("settings")
        compose.onNodeWithText("Дані").performScrollTo().performClick()
        compose.onNodeWithText("Експортувати все").performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("Назад").performClick()
        compose.onNodeWithText("Тестування й діагностика").performScrollTo().performClick()
        compose.waitUntil(10000) {
            compose.onAllNodesWithText("Служба підключена").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("Експортувати звіт").performScrollTo().assertIsDisplayed()
    }

    @Test fun openAndDismissSoundPanel() {
        compose.openTab("settings")
        compose.onNodeWithTag("nav-settings").assertIsSelected()
        compose.openControl("apps")
        compose.onNodeWithContentDescription("Сортування й видимість").performClick()
        compose.onNodeWithTag("source-installed").assertIsSelected()
        compose.onNodeWithTag("source-system").performClick().assertIsSelected()
        compose.onNodeWithTag("source-all").performClick().assertIsSelected()
        compose.onNodeWithText("Свій звук").performClick().assertIsSelected()
        compose.onNodeWithTag("filter-all").performClick()
        val edit = compose.onAllNodesWithTag("editTone")
        compose.waitUntil(30000) {
            compose.onAllNodesWithText("Завантаження…").fetchSemanticsNodes().isEmpty()
        }
        compose.onNodeWithTag("filter-all").assertIsSelected()
        compose.onNodeWithTag("sheet-close").performClick()
        compose.onNodeWithText("Немає застосунків за цим фільтром").assertDoesNotExist()
        edit.onFirst().performScrollTo().performClick()
        compose.onNodeWithText("Системні звуки").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Аудіо з телефона").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Надіслати тест").assertDoesNotExist()
        compose.onNodeWithContentDescription("Закрити").performClick()
        compose.onNodeWithText("Зберегти").assertDoesNotExist()
        compose.openTab("settings")
    }
}
