package com.sonara.app

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.sonara.app.data.*
import com.sonara.app.logic.RuleEngine
import com.sonara.app.ml.Ml
import com.sonara.app.ui.MainActivity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

class MlWorkflowTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    private fun awaitText(value: String) {
        compose.waitUntil(10000) { compose.onAllNodesWithText(value, substring = true).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun removeUndoAndResetTraining() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assumeTrue(context.packageName == "com.sonara.app.qa110")
        val db = Db.get(context)
        val dao = db.notifDao()
        val body = "Synthetic reminder"
        val prefs = context.getSharedPreferences("sonara", 0)
        prefs.edit().putBoolean("groupApps", false).commit()
        try {
            runBlocking {
                dao.clearAll()
                val row = NotifRecord(pkg = "example.qa", appLabel = "QA", title = "QA",
                    text = body, postedAt = System.currentTimeMillis(), verdict = Action.BLOCK,
                    verdictSource = "ML · QA", userLabel = Action.SILENCE, correctedAfter = 1L)
                dao.insertAll(listOf(row, row.copy(text = "Synthetic payment", userLabel = Action.ALLOW)))
                Ml.rebuild(db)
                assertTrue(db.bayesDao().all().isNotEmpty())
            }
            compose.openTab("notifications")
            awaitText(body)
            compose.onNodeWithText(body).performClick()
            compose.onNodeWithTag("label-SILENCE").assertIsSelected().performScrollTo().performClick()
            awaitText("Знято міток")
            runBlocking {
                val removed = dao.allRecords().single { it.text == body }
                assertNull(removed.userLabel)
                assertNull(removed.correctedAfter)
            }
            compose.onNodeWithText("Скасувати").performClick()
            compose.waitUntil(5000) {
                runBlocking { dao.labeled().any { it.text == body && it.userLabel == Action.SILENCE && it.correctedAfter == 1L } }
            }
            compose.onNodeWithTag("close-notification").performClick()
            compose.openTab("settings")
            compose.onNodeWithText("Машинне навчання").performScrollTo().performClick()
            compose.onNodeWithText("Скинути навчання").performScrollTo().performClick()
            compose.onNodeWithText("Скасувати").performClick()
            runBlocking { assertEquals(2, dao.labeled().size) }
            compose.onNodeWithText("Скинути навчання").performScrollTo().performClick()
            compose.onNodeWithText("Так").performClick()
            awaitText("Мітки й навчену модель видалено")
            runBlocking {
                val rows = dao.allRecords()
                assertEquals(2, rows.size)
                assertTrue(rows.all { it.userLabel == null && it.correctedAfter == null })
                assertTrue(db.bayesDao().all().isEmpty())
            }
        } finally {
            prefs.edit().remove("groupApps").commit()
            runBlocking {
                dao.clearAll()
                Ml.rebuild(db)
            }
        }
    }

    @Test fun learningIndicatorTracksPredictionsAndCorrections() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assumeTrue(context.packageName == "com.sonara.app.qa110")
        val dao = Db.get(context).notifDao()
        val pkg = "com.android.vending"
        assumeTrue(context.packageManager.getInstalledApplications(0).any { it.packageName == pkg })
        fun example(body: String, label: String? = null) = NotifRecord(pkg = pkg, appLabel = "QA",
            title = "Test", text = body, postedAt = System.currentTimeMillis(), verdict = Action.ALLOW,
            verdictSource = "ML · Шаблон", userLabel = label)
        try {
            runBlocking { dao.clearAll() }
            compose.openControl("apps")
            compose.chooseAppSource("system")
            compose.onNode(hasSetTextAction()).performTextReplacement(pkg)
            awaitText("Немає прикладів")
            runBlocking { dao.insertAll(listOf("Оплата", "Переказ", "Покупка").map { example(it, Action.ALLOW) }) }
            awaitText("Навчається")
            runBlocking {
                dao.insertAll(listOf(example("Оплата"), example("Переказ")))
                assertEquals(5, dao.mlRuns().first().single().confident)
            }
            awaitText("Впевнено розпізнає")
            runBlocking {
                dao.insert(example("Інша подія", Action.SILENCE))
                assertTrue(dao.mlRuns().first().isEmpty())
            }
            awaitText("Навчається")
        } finally {
            runBlocking { dao.clearAll() }
        }
    }

    @Test fun trainReviewAndValidateOnSyntheticArchive() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assumeTrue(context.packageName == "com.sonara.app.qa110")
        val db = Db.get(context)
        val engine = RuleEngine(context)
        val pkg = "example.qa"
        val now = System.currentTimeMillis()
        val body = "Чек надіслано 18:29"
        fun row(text: String, action: String?, n: Int) = NotifRecord(pkg = pkg, appLabel = "QA Bank",
            title = "Банк", text = text, postedAt = now - n * 1000L, verdict = Action.ALLOW,
            verdictSource = if (action == null) "ML? · Перевірка" else "Тест", userLabel = action)
        try {
            runBlocking {
                db.notifDao().clearAll()
                db.notifDao().insertAll(listOf(
                    row("Вам доступний кредит 250 грн", Action.BLOCK, 5),
                    row("Знижка на покупки 15%", Action.BLOCK, 4),
                    row("Ваш код входу 314159", Action.ALLOW, 3),
                    row("Нараховано кешбек 37 грн", Action.SILENCE, 2),
                    row("Нараховано кешбек 38 грн", Action.SILENCE, 1),
                    row(body, null, 0),
                ))
                assertEquals(5, Ml.rebuild(db))
                assertEquals(Action.ALLOW, engine.decide(pkg, "Банк", "Ваш код входу 271828").action)
                assertEquals(Action.BLOCK, engine.decide(pkg, "Банк", "Вам доступний кредит 100 грн").action)
                assertEquals(Action.SILENCE, engine.decide(pkg, "Банк", "Нараховано кешбек 14 грн").action)
                assertEquals(Action.BLOCK, engine.preview(pkg, Action.BLOCK).action)
                assertEquals(1, db.notifDao().pendingReview().first().size)
            }
            compose.onNodeWithTag("nav-home").assertIsSelected()
            compose.openTab("settings")
            compose.onNodeWithText("Машинне навчання").performScrollTo().performClick()
            awaitText("Перевірити прогнози · 1")
            compose.onNodeWithText("Перевірити прогнози · 1").performScrollTo().performClick()
            awaitText(body)
            compose.onNodeWithText(body, substring = true).performClick()
            compose.waitUntil(5000) { compose.onAllNodesWithTag("label-BLOCK").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithTag("label-BLOCK").performScrollTo().performClick()
            awaitText("Мітку збережено")
            compose.onNodeWithTag("label-BLOCK").assertIsSelected()
            compose.onNodeWithText("Скасувати").performClick()
            compose.waitUntil(5000) { compose.onAllNodes(hasTestTag("label-BLOCK") and isNotSelected()).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithTag("label-BLOCK").assertIsNotSelected()
            compose.onNodeWithTag("label-SILENCE").performScrollTo().performClick()
            compose.onNodeWithTag("close-notification").performClick()
            compose.onNodeWithContentDescription("Закрити").performClick()
            compose.waitUntil(10000) {
                runBlocking { engine.decide(pkg, "Банк", "Чек надіслано 19:10").action == Action.SILENCE }
            }
            runBlocking {
                assertTrue(db.notifDao().pendingReview().first().isEmpty())
                val traffic = db.notifDao().traffic(now - 60000, now + 1000).first()
                assertEquals(6, traffic.sumOf { it.total })
                assertEquals(1, traffic.sumOf { it.corrected })
            }
            compose.onNodeWithText("Додаткові налаштування").performScrollTo().performClick()
            awaitText("Навчальних прикладів")
            compose.onNodeWithText("Перевірити точність").performScrollTo().performClick()
            awaitText("Навчання · 5")
            compose.onNodeWithContentDescription("Назад").performClick()
            compose.onNodeWithText("Статистика").performScrollTo().performClick()
            compose.onNodeWithText("За весь час").performClick()
            awaitText("Виправлено")
            compose.onNodeWithText("QA Bank").performScrollTo().assertIsDisplayed()
        } finally {
            runBlocking {
                db.notifDao().clearAll()
                Ml.rebuild(db)
            }
        }
    }
}
