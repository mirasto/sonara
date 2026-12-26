package com.sonara.app

import androidx.test.platform.app.InstrumentationRegistry
import com.sonara.app.data.*
import com.sonara.app.logic.*
import com.sonara.app.service.SnoozeStore
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/** State that must survive a restart of the service or the end of a night. */
class ServiceStateTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext

    @Before fun guard() = assumeTrue(ctx.packageName == "com.sonara.app.qa110")

    @Test fun nightChoiceEndsWithTheNight() {
        val prefs = Prefs.get(ctx)
        val old = listOf(prefs.quickMode, prefs.notifAlertMode, prefs.nightMode)
        val enabled = prefs.nightEnabled
        val hours = prefs.nightStart to prefs.nightEnd
        try {
            prefs.nightEnabled = false
            Modes.applyManual(prefs, Modes.VIBRATE)
            val now = Modes.minutesOfDay()
            prefs.nightMode = Modes.SILENT
            prefs.nightStart = (now + 1439) % 1440
            prefs.nightEnd = (now + 60) % 1440
            prefs.nightEnabled = true
            assertEquals(Modes.SILENT, Modes.notificationMode(prefs))
            for (mode in Modes.choices) {
                Modes.applyManual(prefs, mode)
                assertEquals(mode, Modes.notificationMode(prefs))
            }
            prefs.nightEnabled = false // The night is over
            assertEquals(Modes.VIBRATE, Modes.notificationMode(prefs))
        } finally {
            prefs.quickMode = old[0]; prefs.notifAlertMode = old[1]; prefs.nightMode = old[2]
            prefs.nightStart = hours.first; prefs.nightEnd = hours.second
            prefs.nightEnabled = enabled
            Modes.clearOverride(prefs)
        }
    }

    @Test fun snoozesSurviveRestart() {
        ctx.getSharedPreferences("snoozes", 0).edit().clear().commit()
        try {
            var time = 1_000_000L
            SnoozeStore(ctx) { time }.apply { assertFalse(isEmpty()); sync(listOf("old", "user"), listOf("old")); add("new") }
            val store = SnoozeStore(ctx) { time }
            assertTrue("old" in store && "new" in store)
            assertFalse("user" in store)
            store.sync(listOf("old"), emptyList())
            assertTrue("A fresh entry waits for Android", "new" in store)
            time += 120_000
            store.sync(listOf("old"), listOf("later"))
            assertFalse("new" in store || "later" in store)
            store.remove("old")
            assertTrue(store.isEmpty())
            assertTrue(ctx.getSharedPreferences("snoozes", 0).all.keys.none { "old" in it })
        } finally { ctx.getSharedPreferences("snoozes", 0).edit().clear().commit() }
    }

    @Test fun updatesDoNotCountAsHits() = runBlocking {
        val dao = Db.get(ctx).ruleDao()
        val pkg = "example.audit.hits"
        try {
            dao.upsertAppRule(AppRule(pkg, "QA", Action.SILENCE))
            RuleCache.refresh(ctx)
            val engine = RuleEngine(ctx)
            assertEquals(Action.SILENCE, engine.decide(pkg, "a", "b", count = false).action)
            engine.decide(pkg, "a", "b")
            Thread.sleep(500)
            assertEquals(1L, dao.appRule(pkg)?.hits)
            // A sweep right after the change must see it.
            dao.deleteAppRule(pkg)
            RuleCache.refresh(ctx)
            assertNull(RuleCache.appRule(ctx, pkg))
        } finally { dao.deleteAppRule(pkg) }
    }
}
