package com.sonara.app

import android.app.role.RoleManager
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.sonara.app.ui.MainActivity
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

class NavigationTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private val instrument = InstrumentationRegistry.getInstrumentation()
    private val app = instrument.targetContext
    private fun click(tag: String) = compose.onNodeWithTag(tag).performScrollTo().performClick()

    @Test fun guideSearchExpandAndReturn() {
        assumeTrue(app.packageName.endsWith(".qa110"))
        compose.openTab("settings")
        compose.onNode(hasSetTextAction()).performTextInput("довідка")
        compose.onNodeWithText("Як працює Sonara").performScrollTo().performClick()
        val question = compose.onNodeWithText("Чи треба позначати кожне сповіщення?")
        val answer = compose.onNodeWithText("Жовта крапка", substring = true)
        answer.assertDoesNotExist()
        question.performScrollTo().performClick()
        answer.performScrollTo().assertIsDisplayed()
        question.performScrollTo().performClick()
        answer.assertDoesNotExist()
        compose.onNodeWithText("Де зберігаються дані?").performScrollTo().performClick()
        compose.onNodeWithText("експортувати резервну копію", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("Назад").performClick()
        compose.onNodeWithText("довідка").assertExists()
    }

    @Test fun searchAndSoundShortcut() {
        compose.onNodeWithTag("nav-home").assertIsSelected()
        compose.onNodeWithText("Потребують перевірки").assertDoesNotExist()
        compose.openTab("settings")
        compose.onNodeWithText("Доступ до сповіщень").performScrollTo().assertIsDisplayed()
        // Optional until the phone refuses to mute original sounds directly.
        compose.onNodeWithText("Керування «Не турбувати»").assertDoesNotExist()
        compose.onNode(hasSetTextAction()).performScrollTo().performTextInput("звук")
        compose.onNodeWithText("Оформлення").assertDoesNotExist()
        compose.onNodeWithText("Звук").performScrollTo().performClick()
        compose.onNodeWithText("Режим роботи").assertIsDisplayed()
        compose.onNodeWithContentDescription("Назад").performClick()
        compose.onNodeWithText("Звук").assertIsDisplayed()
    }

    @Test fun appearanceAndVisibility() {
        assumeTrue(app.packageName.endsWith(".qa110"))
        compose.openTab("settings")
        compose.onNodeWithText("Оформлення").performScrollTo().performClick()
        for (theme in listOf("dark", "light", "system")) {
            click("theme-$theme").assertIsSelected()
            assertEquals(theme, app.getSharedPreferences("sonara", 0).getString("theme", null))
        }
        val toggle = "toggle-Показувати розділ «Правила»"
        click(toggle)
        compose.openTab("control")
        compose.onNodeWithTag("control-rules").assertDoesNotExist()
        compose.openTab("settings")
        compose.onNodeWithText("Оформлення").performScrollTo().performClick()
        click(toggle)
        compose.openControl("rules")
        compose.onNodeWithText("До сповіщень").performScrollTo().performClick()
        compose.onNodeWithText("Історія дзвінків").assertDoesNotExist()
    }

    @Test fun declineCallRole() {
        assumeTrue(app.packageName.endsWith(".qa110"))
        compose.openControl("calls")
        val roles = app.getSystemService(RoleManager::class.java)!!
        val role = RoleManager.ROLE_CALL_SCREENING
        assertFalse(roles.isRoleHeld(role))
        val toggle = "toggle-Фільтр дзвінків"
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
            app.getSharedPreferences("sonara", 0).edit().putBoolean("callsEnabled", false).apply()
        }
    }

    @Test fun addAndCheckCallNumber() {
        assumeTrue(app.packageName.endsWith(".qa110"))
        val prefs = app.getSharedPreferences("sonara", 0)
        val dao = com.sonara.app.data.Db.get(app).ruleDao()
        prefs.edit().putBoolean("callsEnabled", true).putString("callMode", "ALL").commit()
        kotlinx.coroutines.runBlocking { dao.clearCalls() }
        try {
            compose.openControl("calls")
            click("add-number-BLOCK")
            compose.onNodeWithTag("number-input").performTextInput("+38044")
            compose.onNodeWithText("Зберегти").assertIsNotEnabled()
            compose.onNodeWithTag("number-match-PREFIX").performClick()
            compose.onNodeWithText("Зберегти").assertIsEnabled().performClick()
            compose.waitUntil(5000) {
                compose.onAllNodesWithText("Починається з +38044").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithTag("number-check").performScrollTo().performTextInput("+380441234567")
            compose.onNodeWithText("Виклик буде заблоковано").performScrollTo().assertIsDisplayed()
        } finally {
            prefs.edit().putBoolean("callsEnabled", false).commit()
            kotlinx.coroutines.runBlocking { dao.clearCalls() }
        }
    }

    @Test fun callsReachableFromSettingsSearch() {
        compose.openTab("settings")
        compose.onNode(hasSetTextAction()).performTextInput("дзвінки")
        compose.onNodeWithText("Дзвінки").performScrollTo().performClick()
        compose.onNodeWithTag("nav-control").assertIsSelected()
        compose.onNodeWithTag("control-calls").assertIsSelected()
    }

    @Test fun backupNeedsMatchingPassword() {
        assumeTrue(app.packageName.endsWith(".qa110"))
        compose.openTab("settings")
        compose.onNodeWithText("Дані").performScrollTo().performClick()
        compose.onNodeWithText("Експортувати все").performScrollTo().performClick()
        val confirm = compose.onNodeWithText("Експортувати")
        val first = compose.onNodeWithTag("backup-password")
        val second = compose.onNodeWithTag("backup-password-repeat")
        first.performTextInput("коротк")
        second.performTextInput("коротк")
        confirm.assertIsNotEnabled()
        first.performTextReplacement("довгий пароль")
        compose.onNodeWithText("Паролі не збігаються.").assertExists()
        confirm.assertIsNotEnabled()
        second.performTextReplacement("довгий пароль")
        compose.onNodeWithText("Паролі не збігаються.").assertDoesNotExist()
        confirm.assertIsEnabled()
        compose.onNodeWithText("Скасувати").performClick()
        first.assertDoesNotExist()
    }

    @Test fun homeBlocksAreOptional() {
        assumeTrue(app.packageName.endsWith(".qa110"))
        val prefs = app.getSharedPreferences("sonara", 0)
        val keys = listOf("homeToday", "homeLabels", "homeRecent")
        val titles = listOf("Сьогодні", "Потрібна мітка", "Останні")
        prefs.edit().apply { keys.forEach { remove(it) } }.commit()
        try {
            compose.onNodeWithText("Сьогодні").assertDoesNotExist()
            compose.onNodeWithText("Останні").assertDoesNotExist()
            compose.openTab("settings")
            compose.onNodeWithText("Оформлення").performScrollTo().performClick()
            titles.forEach { click("toggle-$it").assertIsOn() }
            keys.forEach { assertTrue(prefs.getBoolean(it, false)) }
            compose.openTab("home")
            compose.onNodeWithText("Сьогодні").performScrollTo().assertIsDisplayed()
            compose.waitUntil(5000) { compose.onAllNodesWithText("Останні").fetchSemanticsNodes().isNotEmpty() }
        } finally { prefs.edit().apply { keys.forEach { remove(it) } }.commit() }
    }

    @Test fun bothModesAreExplained() {
        assumeTrue(app.packageName.endsWith(".qa110"))
        val prefs = com.sonara.app.data.Prefs.get(app)
        val quiet = prefs.quietMode
        val night = prefs.nightEnabled
        try {
            compose.runOnIdle { prefs.quietMode = true; prefs.nightEnabled = false }
            compose.onNodeWithTag("both-modes-hint").assertDoesNotExist()
            compose.runOnIdle { prefs.nightEnabled = true }
            compose.onNodeWithTag("both-modes-hint").performScrollTo().assertIsDisplayed()
            compose.runOnIdle { prefs.quietMode = false }
            compose.onNodeWithTag("both-modes-hint").assertDoesNotExist()
        } finally { prefs.quietMode = quiet; prefs.nightEnabled = night }
    }

    @Test fun homeModeMatchesSoundSettings() {
        val prefs = com.sonara.app.data.Prefs.get(app)
        val old = com.sonara.app.logic.Modes.notificationMode(prefs)
        try {
            for (mode in com.sonara.app.logic.Modes.choices) {
                compose.onNodeWithTag("home-mode-$mode").performScrollTo().performClick().assertIsSelected()
                assertEquals(mode, com.sonara.app.logic.Modes.notificationMode(prefs))
            }
        } finally { com.sonara.app.logic.Modes.applyManual(prefs, old) }
    }
}
