package com.sonara.legacy

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.sonara.legacy.ui.MainActivity
import org.junit.Rule
import org.junit.Test

class SoundPanelTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun openBackupAndDiagnostics() {
        compose.onNodeWithTag("nav-3").performClick()
        compose.onNodeWithText("Дані та приватність").performScrollTo().performClick()
        compose.onNodeWithText("Експортувати все").performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("Назад").performClick()
        compose.onNodeWithText("Діагностика").performScrollTo().performClick()
        compose.waitUntil(10000) {
            compose.onAllNodesWithText("Служба підключена").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("Експортувати звіт").performScrollTo().assertIsDisplayed()
    }

    @Test fun openAndDismissSoundPanel() {
        compose.onNodeWithTag("nav-3").performClick()
        compose.onNodeWithTag("nav-3").assertIsSelected()
        compose.onNodeWithText("Застосунки").performClick()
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
        compose.onNodeWithText("Немає застосунків за цим фільтром").assertDoesNotExist()
        edit.onFirst().performScrollTo().performClick()
        compose.onNodeWithText("Системні мелодії").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Вибрати аудіофайл").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Тестове сповіщення").performScrollTo().assertIsDisplayed()
        compose.onNode(hasScrollAction() and hasAnyDescendant(hasText("Зберегти"))).performTouchInput { swipeDown() }
        compose.onNodeWithText("Зберегти").assertExists()
        compose.onNodeWithText("Скасувати").performScrollTo().performClick()
        compose.onNodeWithText("Зберегти").assertDoesNotExist()
        compose.onNodeWithTag("nav-3").performClick()
    }
}
