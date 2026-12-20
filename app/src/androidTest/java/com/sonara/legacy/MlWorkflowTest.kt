package com.sonara.legacy

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.sonara.legacy.data.*
import com.sonara.legacy.logic.RuleEngine
import com.sonara.legacy.ml.Ml
import com.sonara.legacy.ui.MainActivity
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

    @Test fun trainReviewAndValidateOnSyntheticArchive() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assumeTrue(context.packageName == "com.sonara.legacy.qa14")
        val db = Db.get(context)
        val prefs = Prefs.get(context)
        val engine = RuleEngine(context)
        val pkg = "example.qa"
        val old = prefs.mlEnabled
        val now = System.currentTimeMillis()
        val body = "Чек надіслано 18:29"
        fun row(text: String, action: String?, n: Int) = NotifRecord(pkg = pkg, appLabel = "QA Bank",
            title = "Банк", text = text, postedAt = now - n * 1000L, verdict = Action.ALLOW,
            verdictSource = if (action == null) "ML? · Перевірка" else "Тест", userLabel = action)
        try {
            runBlocking {
                db.notifDao().clearAll()
                prefs.mlEnabled = true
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
            compose.onNodeWithTag("nav-0").assertIsSelected()
            compose.onNodeWithText("Фільтри").performClick()
            compose.onNodeWithText("Потребують перевірки").performClick()
            awaitText(body)
            compose.onNodeWithText(body, substring = true).performClick()
            compose.onNodeWithTag("label-BLOCK").performScrollTo().performClick().assertIsSelected()
            compose.onNodeWithText("Скасувати").performScrollTo().performClick()
            compose.onNodeWithTag("label-BLOCK").assertIsNotSelected()
            compose.onNodeWithTag("label-SILENCE").performScrollTo().performClick().assertIsSelected()
            compose.onNodeWithText("Готово").performScrollTo().performClick()
            compose.waitUntil(10000) {
                runBlocking { engine.decide(pkg, "Банк", "Чек надіслано 19:10").action == Action.SILENCE }
            }
            runBlocking {
                assertTrue(db.notifDao().pendingReview().first().isEmpty())
                val traffic = db.notifDao().traffic(now - 60000, now + 1000).first()
                assertEquals(6, traffic.sumOf { it.total })
                assertEquals(1, traffic.sumOf { it.corrected })
            }
            compose.onNodeWithTag("nav-3").performClick()
            compose.onNodeWithText("Машинне навчання").performScrollTo().performClick()
            awaitText("Навчальних прикладів · 6")
            compose.onNodeWithText("Перевірити точність").performScrollTo().performClick()
            awaitText("Навчання · 5")
            compose.onNodeWithContentDescription("Назад").performClick()
            compose.onNodeWithText("Статистика").performScrollTo().performClick()
            compose.onNodeWithText("7 днів").performClick()
            awaitText("Виправлено · 1")
            compose.onNodeWithText("QA Bank").performScrollTo().assertIsDisplayed()
        } finally {
            prefs.mlEnabled = old
            runBlocking {
                db.notifDao().clearAll()
                Ml.rebuild(db)
            }
        }
    }
}
