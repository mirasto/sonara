package com.sonara.app

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.sonara.app.data.*
import com.sonara.app.logic.*
import com.sonara.app.ml.Ml
import com.sonara.app.ui.MainActivity
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class Release15Test {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private val app = InstrumentationRegistry.getInstrumentation().targetContext
    @Before fun isolated() = assumeTrue(app.packageName == "com.sonara.app.qa110")

    private fun open(title: String) {
        compose.openTab("settings")
        compose.onNodeWithText(title).performScrollTo().performClick()
    }

    @Test fun testNotificationsAreOptIn() {
        val prefs = Prefs.get(app)
        prefs.testNotifications = false
        open("Тестування й діагностика")
        val toggle = compose.onNodeWithTag("toggle-Тестові сповіщення")
        try {
            toggle.performScrollTo().assertIsOff()
            compose.onNodeWithText("Тестове сповіщення").assertDoesNotExist()
            toggle.performClick().assertIsOn()
            compose.onNodeWithText("Тестове сповіщення").performScrollTo().assertIsDisplayed()
            assertTrue(prefs.testNotifications)
        } finally { prefs.testNotifications = false }
    }

    @Test fun notificationFilters() {
        compose.openTab("notifications")
        compose.onNodeWithContentDescription("Фільтри").performClick()
        compose.onNodeWithTag("source-system").performClick().assertIsSelected()
        compose.onNodeWithTag("source-installed").performClick().assertIsSelected()
        compose.onNodeWithText("7 днів").performClick().assertIsSelected()
        compose.onNodeWithTag("toggle-З міткою").performClick().assertIsOn()
        compose.onNodeWithText("Скинути").performClick()
        compose.onNodeWithTag("toggle-З міткою").assertIsOff()
        compose.onNodeWithText("Показати · ", substring = true).performClick()
        compose.onNodeWithTag("verdict-BLOCK").performClick().assertIsSelected()
    }

    @Test fun appActionSavesImmediately() {
        val dao = Db.get(app).ruleDao()
        compose.openControl("apps")
        val before = runBlocking { dao.appRulesSnapshot() }
        assertTrue(before.isEmpty())
        compose.waitUntil(15000) { compose.onAllNodesWithTag("editTone").fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodesWithTag("editTone").onFirst().performClick()
        try {
            compose.onNode(hasAnyAncestor(isDialog()) and hasText("Тихо")).performClick()
            compose.waitUntil(5000) { runBlocking { dao.appRulesSnapshot().singleOrNull()?.action == Action.SILENCE } }
            compose.onNodeWithContentDescription("Закрити").performClick()
            compose.onAllNodesWithTag("editTone").onFirst().performClick()
            compose.onNode(hasAnyAncestor(isDialog()) and hasText("Тихо")).assertIsSelected()
        } finally { runBlocking { dao.clearApps() } }
    }

    @Test fun settingsKeepScrollAndShowAccess() {
        open("Дозволи")
        compose.onNodeWithText("Сповіщення Sonara").performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("Назад").performClick()
        compose.onNodeWithText("Дозволи").assertIsDisplayed()
        compose.onNodeWithText("Пошук у налаштуваннях").assertExists()
    }

    @Test fun workModeIsShared() {
        val prefs = Prefs.get(app)
        val old = Modes.notificationMode(prefs)
        try {
            open("Звук")
            compose.onNodeWithText("Використовувати ML").assertDoesNotExist()
            for (mode in Modes.choices) {
                compose.onNodeWithTag("work-$mode").performScrollTo().performClick().assertIsSelected()
                assertEquals(mode, Modes.notificationMode(prefs))
            }
            compose.onNodeWithTag("work-SILENT").assertIsSelected()
            compose.onNodeWithText("Дзеркальне сповіщення").assertDoesNotExist()
        } finally { Modes.applyManual(prefs, old) }
    }

    @Test fun cancelAndConfirmReset() {
        val db = Db.get(app)
        val prefs = Prefs.get(app)
        val pkg = "sample.qa"
        val copy = File(app.filesDir, "app-sounds/$pkg/copy.mp3")
        val original = File(app.cacheDir, "original.qa")
        original.writeText("sample")
        copy.parentFile!!.mkdirs()
        original.copyTo(copy, overwrite = true)
        prefs.setAppSound(pkg, android.net.Uri.fromFile(copy).toString())
        prefs.testNotifications = true
        runBlocking {
            db.notifDao().insert(NotifRecord(pkg = pkg, appLabel = "QA", title = "QA", text = "Test",
                postedAt = 123, verdict = Action.BLOCK, verdictSource = "QA", userLabel = Action.BLOCK))
            db.ruleDao().upsertAppRule(AppRule(pkg, "QA", Action.BLOCK))
            db.ruleDao().insertSenderRule(SenderRule(pkg = pkg, pattern = "QA", inText = false, action = Action.BLOCK))
            db.ruleDao().insertCallRule(CallRule(pattern = "000", action = Action.BLOCK))
            Ml.rebuild(db)
            assertTrue(db.bayesDao().all().isNotEmpty())
        }
        open("Дані")
        val reset = compose.onNodeWithText("Скинути всі дані")
        reset.performScrollTo().performClick()
        compose.onNodeWithText("Скасувати").performClick()
        assertTrue(copy.exists())
        assertTrue(prefs.testNotifications)
        reset.performClick()
        compose.onNodeWithText("Скинути все").performClick()
        compose.waitUntil(10000) { !copy.exists() }
        compose.waitUntil(10000) {
            compose.onAllNodes(hasTestTag("nav-home") and isSelected()).fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals("sample", original.readText())
        original.delete()
        assertFalse(prefs.testNotifications)
        assertEquals("", prefs.appSound(pkg))
        runBlocking {
            assertTrue(db.notifDao().allRecords().isEmpty())
            assertTrue(db.bayesDao().all().isEmpty())
            assertTrue(db.ruleDao().appRulesSnapshot().isEmpty())
            assertTrue(db.ruleDao().senderRulesSnapshot().isEmpty())
            assertTrue(db.ruleDao().callRulesSnapshot().isEmpty())
            assertEquals(Action.ALLOW, RuleEngine(app).decide(pkg, "QA", "Test").action)
        }
    }
}
