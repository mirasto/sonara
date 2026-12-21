package com.sonara.legacy

import android.app.role.RoleManager
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.sonara.legacy.ui.MainActivity
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

class NavigationTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private val instrument = InstrumentationRegistry.getInstrumentation()
    private val app = instrument.targetContext
    private fun click(tag: String) = compose.onNodeWithTag(tag).performScrollTo().performClick()

    @Test fun searchAndSoundShortcut() {
        compose.onNodeWithTag("nav-0").assertIsSelected()
        compose.onNodeWithText("Потребують перевірки").assertDoesNotExist()
        compose.onNodeWithTag("nav-3").performClick()
        compose.onNodeWithText("Не турбувати").performScrollTo().assertIsDisplayed()
        compose.onNode(hasSetTextAction()).performScrollTo().performTextInput("основ")
        compose.onNodeWithText("Оформлення").assertDoesNotExist()
        compose.onNodeWithText("Основні").performScrollTo().performClick()
        compose.onNodeWithTag("open-sound").performScrollTo().performClick()
        compose.onNodeWithText("Режим роботи").assertIsDisplayed()
        compose.onNodeWithContentDescription("Назад").performClick()
        compose.onNodeWithText("Основні").assertIsDisplayed()
    }

    @Test fun appearanceAndVisibility() {
        assumeTrue(app.packageName.endsWith(".qa15"))
        compose.onNodeWithTag("nav-3").performClick()
        compose.onNodeWithText("Оформлення").performScrollTo().performClick()
        for (theme in listOf("dark", "light", "system")) {
            click("theme-$theme").assertIsSelected()
            assertEquals(theme, app.getSharedPreferences("sonara_legacy", 0).getString("theme", null))
        }
        val toggle = "toggle-Показувати вкладку «Правила»"
        click(toggle)
        compose.onNodeWithTag("nav-2").assertDoesNotExist()
        compose.onNodeWithTag("nav-3").assertIsSelected()
        click(toggle)
        compose.onNodeWithTag("nav-2").performClick()
        compose.onNodeWithText("Дзвінки").assertDoesNotExist()
        compose.onNodeWithText("Перейти в архів").performScrollTo().performClick()
        compose.onNodeWithText("Історія дзвінків").assertDoesNotExist()
    }

    @Test fun declineCallRole() {
        assumeTrue(app.packageName.endsWith(".qa15"))
        compose.onNodeWithTag("nav-3").performClick()
        val roles = app.getSystemService(RoleManager::class.java)!!
        val role = RoleManager.ROLE_CALL_SCREENING
        assertFalse(roles.isRoleHeld(role))
        compose.onNodeWithText("Основні").performScrollTo().performClick()
        val toggle = "toggle-Фільтрація дзвінків"
        try {
            click(toggle)
            click("permission-Визначник номера")
            val automation = instrument.uiAutomation
            var opened = false
            for (attempt in 1..30) {
                if (automation.rootInActiveWindow?.packageName?.toString()?.endsWith("permissioncontroller") == true) {
                    opened = true
                    automation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
                    break
                }
                Thread.sleep(100)
            }
            instrument.sendStatus(2, android.os.Bundle().apply { putString("stream", "\nroleDialog=$opened\n") })
            compose.waitUntil(5000) {
                compose.onAllNodesWithText("Стандартні застосунки").fetchSemanticsNodes().isNotEmpty()
            }
            assertFalse(roles.isRoleHeld(role))
            click(toggle).assertIsOff()
            compose.onNodeWithText("Стандартні застосунки").assertDoesNotExist()
        } finally {
            app.getSharedPreferences("sonara_legacy", 0).edit().putBoolean("callsEnabled", false).apply()
        }
    }
}
