package com.sonara.app

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.sonara.app.data.*
import com.sonara.app.logic.AlertOutcome
import com.sonara.app.ml.Ml
import com.sonara.app.ui.MainActivity
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assume.assumeTrue

class ControlsTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private val db by lazy { Db.get(ctx) }
    private val pkg = "example.synthetic"
    private val title = "Synthetic chat"

    @Before fun prepare() {
        assumeTrue(ctx.packageName.endsWith(".qa110"))
        // These scenarios inspect separate rows. TabStateTest covers groups.
        ctx.getSharedPreferences("sonara", 0).edit().putBoolean("groupApps", false).commit()
        runBlocking {
            db.notifDao().clearAll()
            db.notifDao().insertAll((1..2).map {
                NotifRecord(pkg = pkg, appLabel = title, title = "", text = "Нове замовлення $it",
                    postedAt = System.currentTimeMillis(), verdict = Action.ALLOW, verdictSource = "ML? Test")
            })
        }
        compose.openTab("notifications")
        card().assertIsDisplayed()
        compose.waitForIdle()
    }

    @After fun clear() {
        if (ctx.packageName.endsWith(".qa110")) runBlocking {
            ctx.getSharedPreferences("sonara", 0).edit().remove("groupApps").commit()
            Prefs.get(ctx).muteUntil(pkg, 0)
            db.notifDao().clearAll()
            db.ruleDao().deleteAppRule(pkg)
            db.ruleDao().clearSenders()
            Ml.rebuild(db)
        }
    }

    private fun card(): SemanticsNodeInteraction {
        compose.waitUntil(5000) { compose.onAllNodesWithText(title).fetchSemanticsNodes().isNotEmpty() }
        return compose.onAllNodesWithText(title).onFirst()
    }

    private fun labeled(count: Int, action: String? = null) {
        compose.waitUntil(5000) {
            val rows = runBlocking { db.notifDao().labeled() }
            rows.size == count && rows.all { it.userLabel == action }
        }
    }

    @Test fun headerStaysInPlaceWhileScrolling() {
        runBlocking {
            db.notifDao().insertAll((1..80).map {
                NotifRecord(pkg = "android", appLabel = "QA", title = "QA $it", text = "Test $it",
                    postedAt = System.currentTimeMillis(), verdict = Action.ALLOW, verdictSource = "QA")
            })
        }
        compose.waitUntil(5000) { compose.onAllNodesWithText("QA ", substring = true).fetchSemanticsNodes().isNotEmpty() }
        val header = compose.onNodeWithContentDescription("Фільтри")
        val before = header.fetchSemanticsNode().boundsInRoot
        val list = compose.onNode(hasScrollToIndexAction())
        list.performTouchInput { swipeUp() }
        header.assertIsDisplayed()
        Assert.assertEquals(before, header.fetchSemanticsNode().boundsInRoot)
        list.performScrollToIndex(55)
        header.assertIsDisplayed().performClick()
        compose.onNodeWithTag("source-system").performClick()
        compose.waitUntil(5000) { compose.onAllNodesWithText("Показати · 80").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Показати · 80").performClick()
    }

    @Test fun appPickerOnlyOnCreation() {
        runBlocking {
            db.ruleDao().insertSenderRule(SenderRule(pkg = null, pattern = "QA sample", inText = false, action = Action.ALLOW))
        }
        compose.openControl("rules")
        compose.onNodeWithText("QA sample", substring = true).performScrollTo().performClick()
        compose.onNodeWithText("Усі застосунки").assertHasNoClickAction()
        compose.onNodeWithText("Додатково").assertDoesNotExist()
        compose.waitUntil(5000) { compose.onAllNodesWithText("Серед збережених", substring = true)
            .fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Скасувати").performClick()
        compose.onNodeWithText("Створити правило").performScrollTo().performClick()
        compose.onNodeWithText("Усі застосунки").assertHasClickAction()
        compose.onNodeWithText("Зберегти").assertIsNotEnabled()
    }

    @Test fun notificationDialogKeepsTrainingAndSettings() {
        card().performClick()
        compose.onNodeWithText("Налаштування застосунку").assertDoesNotExist()
        compose.onNodeWithText("ML? Test").assertDoesNotExist()
        compose.onNodeWithText("Чому так?").assertDoesNotExist()
        for (action in listOf(Action.ALLOW, Action.SILENCE, Action.BLOCK)) {
            compose.onNodeWithTag("label-$action").assertIsDisplayed()
        }
        compose.onNodeWithTag("notification-rule").assertIsDisplayed()
    }

    @Test fun previewAndSaveContentRule() {
        compose.openControl("rules")
        compose.onNodeWithText("Створити правило").performClick()
        compose.onNodeWithText(pkg).assertDoesNotExist()
        compose.onNodeWithText("Усі застосунки").assertHasClickAction()
        compose.onAllNodes(hasSetTextAction()).onLast().performTextReplacement("замовлення")
        compose.onNodeWithText("Додатково").assertDoesNotExist()
        compose.waitUntil(5000) {
            compose.onAllNodesWithText("Підходить минулих сповіщень: 2").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("Переглянути збіги").performScrollTo().performClick()
        compose.onNodeWithText("Зберегти").performClick()
        compose.waitUntil(5000) { runBlocking { db.ruleDao().senderRulesSnapshot().size == 1 } }
        val rule = runBlocking { db.ruleDao().senderRulesSnapshot().single() }
        Assert.assertNull(rule.pkg)
        Assert.assertEquals("PHRASE", rule.contentMode)
        Assert.assertEquals("замовлення", rule.pattern)
        labeled(0)
    }

    @Test fun unifiedRuleFields() {
        compose.openControl("rules")
        for (body in listOf("", "поповнено")) {
            compose.onNodeWithText("Створити правило").performClick()
            val fields = compose.onAllNodes(hasSetTextAction())
            fields.assertCountEquals(2)
            fields[1].performTextClearance()
            compose.onNodeWithText("Зберегти").assertIsNotEnabled()
            fields[0].performTextReplacement("Київстар")
            if (body.isNotEmpty()) fields[1].performTextReplacement(body)
            compose.onNodeWithText("Зберегти").performClick()
            val count = if (body.isEmpty()) 1 else 2
            compose.waitUntil(5000) { runBlocking { db.ruleDao().senderRulesSnapshot().size == count } }
            val rule = runBlocking { db.ruleDao().senderRulesSnapshot().last() }
            Assert.assertEquals(body.ifEmpty { "Київстар" }, rule.pattern)
            Assert.assertEquals(if (body.isEmpty()) null else "Київстар", rule.titleFilter)
            Assert.assertEquals(if (body.isEmpty()) null else "PHRASE", rule.contentMode)
            compose.waitUntil(5000) {
                compose.onAllNodesWithText("Київстар", substring = true).fetchSemanticsNodes().size == count &&
                    compose.onAllNodes(isDialog()).fetchSemanticsNodes().isEmpty()
            }
            compose.waitForIdle()
        }
    }

    @Test fun activeAppRuleIsShown() {
        runBlocking { db.ruleDao().upsertAppRule(AppRule(pkg, title, Action.SILENCE)) }
        card().performClick()
        val active = "Активне правило застосунку · Тихо"
        compose.waitUntil(5000) { compose.onAllNodesWithText(active).fetchSemanticsNodes().isNotEmpty() }
        labeled(0)
    }

    @Test fun ruleFromNotificationIsFilledInAndThenEdited() {
        runBlocking {
            db.notifDao().insertAll(listOf(NotifRecord(pkg = pkg, appLabel = title, title = "Приклад відправника",
                text = "Замовлення 123 готове", postedAt = System.currentTimeMillis(), verdict = Action.ALLOW, verdictSource = "QA")))
        }
        compose.waitUntil(5000) { compose.onAllNodesWithText("Приклад відправника").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Приклад відправника").performClick()
        val button = compose.onNodeWithTag("notification-rule")
        button.assertTextContains("Створити правило").performClick()
        val fields = compose.onAllNodes(hasSetTextAction() and hasAnyAncestor(isDialog()))
        fields[0].assertTextContains("Приклад відправника")
        compose.onNodeWithText("Застосунки").assertDoesNotExist()
        compose.onNodeWithText("Усі застосунки").assertDoesNotExist()
        compose.waitUntil(5000) { compose.onAllNodesWithText("Підходить минулих сповіщень: 1").fetchSemanticsNodes().isNotEmpty() }
        fields[1].assertTextContains("Замовлення 123 готове")
        fields[1].performTextReplacement("")
        compose.onNodeWithTag("match-PHRASE").assertDoesNotExist()
        fields[1].performTextReplacement("замовлення оплата")
        compose.onNodeWithTag("match-PHRASE").performScrollTo().assertIsSelected()
        compose.onNodeWithTag("match-ANY").performScrollTo().performClick().assertIsSelected()
        compose.onNodeWithText("Хоча б одне з цих слів.").assertExists()
        compose.onNodeWithTag("sender-ALLOW").assertIsSelected()
        compose.onNodeWithTag("sender-BLOCK").performScrollTo().performClick()
        // Turning the phone must keep the window and everything entered in it.
        val activity = compose.activity
        try {
            for ((request, expected) in listOf(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE to Configuration.ORIENTATION_LANDSCAPE,
                ActivityInfo.SCREEN_ORIENTATION_PORTRAIT to Configuration.ORIENTATION_PORTRAIT)) {
                activity.requestedOrientation = request
                compose.waitUntil(5000) { activity.resources.configuration.orientation == expected }
                compose.waitForIdle()
                fields[1].assertTextContains("замовлення оплата")
                compose.onNodeWithTag("sender-BLOCK").assertIsSelected()
                // On a short window the buttons scroll with the fields, otherwise they stay in place.
                if (expected == Configuration.ORIENTATION_LANDSCAPE) fields[1].performScrollTo().assertIsDisplayed()
                val save = compose.onNodeWithText("Зберегти")
                runCatching { save.performScrollTo() }
                save.assertIsDisplayed()
            }
        } finally { activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT }
        compose.onNodeWithText("Зберегти").performClick()
        compose.waitUntil(5000) { runBlocking { db.ruleDao().senderRulesSnapshot().size == 1 } }
        val rule = runBlocking { db.ruleDao().senderRulesSnapshot().single() }
        Assert.assertEquals(listOf(pkg, "Приклад відправника", "замовлення оплата", Action.BLOCK, "ANY"),
            listOf(rule.pkg, rule.titleFilter, rule.pattern, rule.action, rule.contentMode))
        compose.waitUntil(5000) { runCatching { button.assertTextContains("Змінити правило") }.isSuccess }
        compose.waitUntil(5000) { compose.onAllNodesWithTag("sender-BLOCK").fetchSemanticsNodes().isEmpty() }
        button.performClick()
        compose.onNodeWithTag("sender-SILENCE").performScrollTo().performClick()
        compose.onNodeWithText("Зберегти").performClick()
        compose.waitUntil(5000) { runBlocking {
            db.ruleDao().senderRulesSnapshot().map { it.id to it.action } == listOf(rule.id to Action.SILENCE)
        } }
        labeled(0)
    }

    @Test fun gesturesAndProfile() {
        val before = card().fetchSemanticsNode().boundsInRoot.top
        card().performTouchInput { swipeLeft() }
        card().performTouchInput { swipeRight() }
        compose.waitForIdle()
        labeled(0)
        compose.onNodeWithText("Мітку збережено").assertDoesNotExist()
        card().performClick()
        compose.onNodeWithTag("label-SILENCE").performClick()
        labeled(1, Action.SILENCE)
        // The message appears a few frames after the label reaches the database.
        compose.waitUntil(3000) { runCatching { compose.onNodeWithText("Мітку збережено").assertIsDisplayed() }.isSuccess }
        Assert.assertEquals(before, card().fetchSemanticsNode().boundsInRoot.top, 1f)
        compose.onNodeWithText("Скасувати").performClick()
        labeled(0)
        compose.onNodeWithTag("label-SILENCE").assertIsNotSelected()
        compose.onNodeWithTag("label-ALLOW").performClick()
        labeled(1, Action.ALLOW)
        compose.onNodeWithTag("label-ALLOW").assertIsSelected()
        compose.onNodeWithTag("label-BLOCK").performClick()
        labeled(1, Action.BLOCK)
        compose.onNodeWithTag("label-BLOCK").assertIsSelected().performClick()
        labeled(0)
        compose.onNodeWithTag("label-BLOCK").assertIsNotSelected()
        compose.onNodeWithTag("close-notification").performClick()
        card().performTouchInput { longClick() }
        compose.onNodeWithTag("label-BLOCK").performClick()
        labeled(1, Action.BLOCK)
        compose.onNodeWithTag("label-BLOCK").assertIsSelected()
        compose.onNodeWithTag("close-notification").performClick()
        card().performClick()
        compose.onNodeWithText("Тимчасово приглушити").assertDoesNotExist()
        labeled(1, Action.BLOCK)
    }

    @Test fun muteOnlyFromApps() {
        val target = "com.android.vending"
        compose.openControl("apps")
        compose.chooseAppSource("system")
        compose.onNode(hasSetTextAction()).performTextReplacement(target)
        compose.waitUntil(10000) { compose.onAllNodesWithTag("editTone").fetchSemanticsNodes().size == 1 }
        compose.onNodeWithTag("editTone").performScrollTo().performClick()
        compose.onNodeWithText("Системні звуки").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Аудіо з телефона").assertExists()
        compose.onNodeWithText("Спільна мелодія").assertDoesNotExist()
        compose.onNodeWithText("Тимчасово приглушити").performScrollTo().performClick()
        compose.onAllNodes(isDialog()).assertCountEquals(1)
        listOf("1 год", "8 год", "До 08:00").forEach { compose.onNodeWithText(it).assertExists() }
        compose.onNodeWithText("15 хв").performScrollTo().performClick()
        Assert.assertTrue(Prefs.get(ctx).mutedUntil(target) > System.currentTimeMillis())
        Assert.assertEquals(0L, Prefs.get(ctx).mutedUntil(pkg))
        compose.onNodeWithText("Тихо до", substring = true).performScrollTo().performClick()
        Assert.assertEquals(0L, Prefs.get(ctx).mutedUntil(target))
    }

    /** Home and the notification list must show the same icon for the same notification. */
    @Test fun iconsMatchOnHomeAndInTheList() {
        val prefs = ctx.getSharedPreferences("sonara", 0)
        val rows = mapOf(AlertOutcome.SOUND to "Зі звуком", AlertOutcome.NIGHT to "Без звуку: нічний режим",
            AlertOutcome.VIBRATION to "Лише вібрація", null to "Потрібна мітка")
        fun await(icon: String) = compose.waitUntil(5000) {
            compose.onAllNodesWithContentDescription(icon).fetchSemanticsNodes().isNotEmpty()
        }
        runBlocking {
            db.notifDao().clearAll()
            db.notifDao().insertAll(rows.keys.mapIndexed { i, outcome ->
                NotifRecord(pkg = pkg, appLabel = title, title = "Row $i", text = "Text $i",
                    postedAt = System.currentTimeMillis(), verdict = Action.ALLOW, outcome = outcome,
                    verdictSource = if (outcome == null) "ML? Test" else "Test")
            })
        }
        rows.values.forEach(::await)
        prefs.edit().putBoolean("homeRecent", true).commit()
        try {
            compose.openTab("home")
            compose.waitUntil(5000) { compose.onAllNodesWithText("Останні").fetchSemanticsNodes().isNotEmpty() }
            rows.values.forEach(::await)
        } finally { prefs.edit().remove("homeRecent").commit() }
    }

    @Test fun needsLabelFilterGroupsAndClearsDots() {
        fun awaitDots(count: Int) = compose.waitUntil(5000) {
            compose.onAllNodesWithContentDescription("Потрібна мітка").fetchSemanticsNodes().size == count
        }
        awaitDots(2)
        compose.onNodeWithContentDescription("Фільтри").performClick()
        compose.onNodeWithTag("toggle-Потрібна мітка").performScrollTo().performClick().assertIsOn()
        compose.onNodeWithText("Показати · 1").performClick()
        awaitDots(1)
        card().performClick()
        compose.onNodeWithText("Застосувати до всієї групи · 2").assertExists()
        compose.onNodeWithTag("label-SILENCE").performClick()
        labeled(2, Action.SILENCE)
        awaitDots(0)
        compose.onNodeWithText("Немає сповіщень для розмітки").assertExists()
        // The list updates on commit, the undo message follows once the transaction returns.
        compose.waitUntil(5000) { compose.onAllNodesWithText("Скасувати").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Скасувати").performClick()
        labeled(0)
        awaitDots(1)
        compose.onNodeWithTag("close-notification").performClick()
        compose.onNodeWithContentDescription("Скинути фільтри").performClick()
        awaitDots(2)
        card().performClick()
        compose.onNodeWithTag("label-ALLOW").performClick()
        labeled(1, Action.ALLOW)
        awaitDots(0)
        compose.onNodeWithContentDescription("Мітка · Зі звуком").assertExists()
    }

    @Test fun groupLabelAndUndo() {
        compose.openTab("settings")
        compose.onNodeWithText("Машинне навчання").performScrollTo().performClick()
        compose.waitUntil(5000) { compose.onAllNodesWithText("Перевірити прогнози · 1").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Перевірити прогнози · 1").performClick()
        card().performClick()
        compose.onNodeWithText("Застосувати до всієї групи · 2").assertExists()
        compose.onNodeWithTag("label-SILENCE").performClick()
        labeled(2, Action.SILENCE)
        compose.onNodeWithText("Скасувати").performClick()
        labeled(0)
    }
}
