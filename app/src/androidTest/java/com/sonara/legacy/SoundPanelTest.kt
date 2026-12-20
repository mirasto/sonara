package com.sonara.legacy

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.sonara.legacy.ui.MainActivity
import org.junit.Rule
import org.junit.Test

class SoundPanelTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun openAndDismissSoundPanel() {
        compose.onNodeWithText("Головна").performClick()
        compose.onNodeWithText("Налаштування").assertIsDisplayed()
        compose.onNodeWithText("Застосунки").performClick()
        compose.onNodeWithText("Свій звук").performClick().assertIsSelected()
        compose.onNodeWithText("Усі").performClick()
        val edit = compose.onAllNodesWithTag("editTone")
        compose.waitUntil(30000) {
            compose.onAllNodesWithText("Завантаження…").fetchSemanticsNodes().isEmpty()
        }
        compose.onNodeWithText("Усі").assertIsSelected()
        compose.onNodeWithText("Немає застосунків за цим фільтром").assertDoesNotExist()
        edit.onFirst().performScrollTo().performClick()
        compose.onNodeWithText("Системні мелодії").assertIsDisplayed()
        compose.onNodeWithText("Вибрати аудіофайл").assertIsDisplayed()
        compose.onNodeWithText("Скасувати").performClick()
        compose.onNodeWithText("Зберегти").assertDoesNotExist()
        compose.onNodeWithText("Головна").performClick()
    }
}
