package com.sonara.app

import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.test.platform.app.InstrumentationRegistry
import com.sonara.app.data.*
import com.sonara.app.logic.RuleEngine
import com.sonara.app.ml.Ml
import com.sonara.app.ui.*
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assume.assumeTrue

class AuditUiTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val ctx = inst.targetContext
    private val db by lazy { Db.get(ctx) }
    private val target = "com.android.vending"
    private val pkg = "example.audit.synthetic"
    private val enabled get() = ctx.packageName == "com.sonara.app.qa110" &&
        InstrumentationRegistry.getArguments().getString("audit") == "true"

    @Before fun guard() {
        assumeTrue(enabled)
        ctx.getSharedPreferences("sonara", 0).edit().putBoolean("groupApps", false).commit()
        compose.openTab("notifications")
    }

    private fun seed(long: Boolean = false) {
        runBlocking {
            db.notifDao().clearAll()
            db.notifDao().insertAll(listOf(123, 456).map {
                NotifRecord(pkg = pkg, appLabel = "Synthetic", title = if (long) "Заголовок ".repeat(20) else "",
                    text = "Нове замовлення $it" + if (long) " Повідомлення".repeat(160) else "",
                    postedAt = System.currentTimeMillis(), verdict = Action.ALLOW, verdictSource = "ML? QA")
            })
        }
        compose.waitUntil(5000) { compose.onAllNodesWithText("Нове замовлення", substring = true).fetchSemanticsNodes().isNotEmpty() }
    }

    @After fun cleanup() {
        if (enabled) runBlocking {
            ctx.getSharedPreferences("sonara", 0).edit().remove("groupApps").commit()
            db.notifDao().clearAll()
            Ml.rebuild(db)
        }
    }

    @Test fun archiveScroll() {
        val now = System.currentTimeMillis()
        runBlocking {
            db.notifDao().clearAll()
            db.notifDao().insertAll(List(1500) {
                NotifRecord(pkg = pkg, appLabel = "Synthetic", title = "Title $it", text = "Order $it",
                    postedAt = now - it * 1000L, verdict = Action.ALLOW, verdictSource = "QA")
            })
        }
        compose.waitUntil(10000) { compose.onAllNodesWithText("Order 0", substring = true).fetchSemanticsNodes().isNotEmpty() }
        val frames = mutableListOf<Long>()
        val listener = android.view.Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
            frames.add(metrics.getMetric(android.view.FrameMetrics.TOTAL_DURATION) / 1000)
        }
        compose.waitForIdle()
        Thread.sleep(600)
        compose.runOnIdle {
            compose.activity.window.addOnFrameMetricsAvailableListener(listener, android.os.Handler(android.os.Looper.getMainLooper()))
        }
        try {
            repeat(3) {
                compose.activity.swipeForProbe(true)
                compose.activity.swipeForProbe(false)
                compose.waitForIdle()
            }
        } finally {
            compose.runOnIdle { compose.activity.window.removeOnFrameMetricsAvailableListener(listener) }
        }
        val sorted = frames.sorted()
        check(sorted.isNotEmpty())
        inst.sendStatus(2, android.os.Bundle().apply {
            putString("audit", "archiveFrames=${sorted.size} p95Us=${sorted[sorted.size * 95 / 100]} over16=${sorted.count { it > 16667 }}")
        })
    }

    @Test fun groupSearch() {
        seed()
        compose.onNodeWithContentDescription("Фільтри").performClick()
        compose.onNodeWithTag("toggle-Потрібна мітка").performScrollTo().performClick()
        compose.onNodeWithText("Показати · 1").performClick()
        compose.onNodeWithContentDescription("Пошук").performClick()
        compose.onNode(hasSetTextAction()).performTextReplacement("123")
        val older = compose.onAllNodesWithText("Нове замовлення 123").fetchSemanticsNodes().size
        compose.onNode(hasSetTextAction()).performTextReplacement("456")
        compose.onNodeWithText("Нове замовлення 456").performClick()
        compose.onNodeWithTag("label-SILENCE").performClick()
        compose.waitUntil(5000) { runBlocking { db.notifDao().labeled().isNotEmpty() } }
        val labeled = runBlocking { db.notifDao().labeled().size }
        check(older == 1 && labeled == 1) { "olderMatches=$older labeled=$labeled" }
        check(runBlocking { db.notifDao().labeled().single().text.endsWith("456") })
        compose.onNodeWithText("Скасувати").performClick()
        compose.waitUntil(5000) { runBlocking { db.notifDao().labeled().isEmpty() } }
    }

    @Test fun largeFont() {
        seed(true)
        compose.runOnUiThread {
            compose.activity.setContent {
                val density = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(density.density, 1.6f)) {
                    SonaraTheme { ArchiveScreen() }
                }
            }
        }
        compose.waitUntil(5000) { compose.onAllNodesWithText("Нове замовлення", substring = true).fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodesWithText("Нове замовлення", substring = true).onFirst().performClick()
        for (action in listOf(Action.ALLOW, Action.SILENCE, Action.BLOCK)) {
            compose.onNodeWithTag("label-$action").performScrollTo().assertIsDisplayed().assertHasClickAction()
        }
        compose.onNodeWithTag("notification-rule").performScrollTo().assertIsDisplayed().assertHasClickAction()
    }

    @Test fun muteWithException() {
        val dao = db.ruleDao()
        val p = Prefs.get(ctx)
        val old = runBlocking { dao.appRule(target) }
        val until = p.mutedUntil(target)
        val rule = SenderRule(pkg = target, pattern = "AuditException", action = Action.ALLOW, inText = false)
        val previous = runBlocking { dao.senderRulesSnapshot().map { it.id }.toSet() }
        try {
            runBlocking {
                dao.upsertAppRule(AppRule(target, "Sonara", Action.BLOCK))
                dao.insertSenderRule(rule)
            }
            p.muteUntil(target, System.currentTimeMillis() + 900000)
            val engine = RuleEngine(ctx)
            compose.waitUntil(5000) { runBlocking {
                engine.preview(target, Action.BLOCK).action == Action.BLOCK &&
                    engine.decide(target, rule.pattern, "").action == Action.ALLOW &&
                    engine.decide(target, "Other", "").action == Action.BLOCK
            } }
            compose.openControl("apps")
            compose.chooseAppSource("system")
            compose.onNode(hasSetTextAction()).performTextReplacement(target)
            compose.waitUntil(10000) { compose.onAllNodesWithTag("editTone").fetchSemanticsNodes().size == 1 }
            compose.onNodeWithTag("editTone").performScrollTo().performClick()
            compose.onNodeWithTag("app-action-BLOCK").assertExists()
            check(compose.onAllNodesWithText("Тихо до", substring = true).fetchSemanticsNodes().isNotEmpty()) {
                "Active mute control missing with an allowed exception"
            }
            compose.onNodeWithText("Тихо до", substring = true).performScrollTo().performClick()
            check(p.mutedUntil(target) == 0L)
            check(runBlocking { dao.appRule(target)?.action == Action.BLOCK })
        } finally {
            p.muteUntil(target, until)
            runBlocking {
                dao.senderRulesSnapshot().filter { it.id !in previous && it.pattern == rule.pattern }
                    .forEach { dao.deleteSenderRule(it.id) }
                if (old == null) dao.deleteAppRule(target) else dao.upsertAppRule(old)
            }
        }
    }
}
