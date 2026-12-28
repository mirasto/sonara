package com.sonara.app

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.sonara.app.data.*
import com.sonara.app.ui.MainActivity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** Filters survive a tab switch, and restored rows keep their place in time. */
class TabStateTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext

    @Before fun guard() = assumeTrue(ctx.packageName == "com.sonara.app.qa110")

    @Test fun archiveFilterSurvivesTabs() {
        compose.openTab("notifications")
        compose.onNodeWithTag("verdict-SILENCE").performClick().assertIsSelected()
        compose.openTab("settings")
        compose.openTab("notifications")
        compose.onNodeWithTag("verdict-SILENCE").assertIsSelected()
        compose.activityRule.scenario.recreate()
        compose.waitForIdle()
        compose.onNodeWithTag("verdict-SILENCE").assertIsSelected()
    }

    @Test fun backReturnsHomeFirst() {
        for (tab in listOf("notifications", "control")) {
            compose.openTab(tab)
            compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
            compose.waitForIdle()
            compose.onNodeWithTag("nav-home").assertIsSelected()
            assertFalse(compose.activity.isFinishing)
        }
    }

    @Test fun backgroundRowsAreHiddenOnRequest() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(ctx, Db::class.java).build()
        try {
            val dao = db.notifDao()
            fun row(time: Long, background: Boolean) = NotifRecord(pkg = "example", appLabel = "QA", title = "",
                text = "$time", postedAt = time, verdict = Action.ALLOW, verdictSource = "ML? · QA", background = background)
            dao.insertAll(listOf(row(300, false), row(200, true), row(100, false)))
            for ((background, expected) in listOf(true to listOf(300L, 200L, 100L), false to listOf(300L, 100L))) {
                assertEquals(expected, dao.filtered(null, null, 0, false, false, false, background).first().map { it.postedAt })
                assertEquals(expected, dao.recent(false, 10, background).first().map { it.postedAt })
                assertEquals(expected, dao.olderPage(null, 0, false, false, false, 1000, 0, 10, background).map { it.postedAt })
                assertEquals(expected.size, dao.verdictCounts(0, false, false, false, background).first().sumOf { it.total })
                assertEquals(expected.size, dao.traffic(0, 1000, background).first().sumOf { it.total })
            }
        } finally { db.close() }
    }

    /** Change a switch in the Appearance settings and return to the notifications. */
    private fun flipInSettings(name: Int) {
        compose.openTab("settings")
        compose.onNodeWithText(AppLanguage.string(R.string.appearance)).performScrollTo().performClick()
        compose.onNodeWithTag("toggle-" + AppLanguage.string(name)).performScrollTo().performClick()
        compose.onNodeWithContentDescription(AppLanguage.string(R.string.back)).performClick()
        compose.openTab("notifications")
    }

    @Test fun settingShowsAndHidesBackgroundRows() {
        val prefs = ctx.getSharedPreferences("sonara", 0)
        prefs.edit().remove("hideBackground").commit()
        val dao = Db.get(ctx).notifDao()
        val title = "Background sync example"
        runBlocking {
            dao.insert(NotifRecord(pkg = "example.sync", appLabel = "QA", title = title, text = "Syncing",
                postedAt = System.currentTimeMillis(), verdict = Action.ALLOW, verdictSource = "QA", background = true))
        }
        fun shown() = compose.onAllNodesWithText(title, substring = true).fetchSemanticsNodes().isNotEmpty()
        try {
            compose.openTab("notifications")
            compose.waitForIdle()
            assertFalse(shown())
            flipInSettings(R.string.hide_background)
            compose.waitUntil(5_000) { shown() }
            flipInSettings(R.string.hide_background)
            compose.waitUntil(5_000) { !shown() }
            assertTrue(prefs.getBoolean("hideBackground", false))
        } finally {
            prefs.edit().remove("hideBackground").commit()
            runBlocking { dao.clearAll() }
        }
    }

    @Test fun appGroupOpensAndCanBeTurnedOff() {
        val prefs = ctx.getSharedPreferences("sonara", 0)
        prefs.edit().remove("groupApps").commit()
        val dao = Db.get(ctx).notifDao()
        fun row(pkg: String, text: String, ago: Long) = NotifRecord(pkg = pkg, appLabel = "App $pkg", title = "",
            text = text, postedAt = System.currentTimeMillis() - ago, verdict = Action.ALLOW, verdictSource = "QA")
        runBlocking {
            dao.clearAll()
            dao.insertAll(listOf(row("example.chat", "Newest", 0), row("example.bank", "Single", 1), row("example.chat", "Older", 2)))
        }
        fun shown(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
        try {
            compose.openTab("notifications")
            compose.waitUntil(5_000) { shown("App example.chat · 2") }
            assertTrue(shown("Newest") && shown("Single") && !shown("Older"))
            compose.onNodeWithTag("group-example.bank").assertDoesNotExist()
            compose.onNodeWithTag("group-example.chat").performClick()
            compose.waitUntil(5_000) { shown("Older") }
            compose.onNodeWithText("Older").performClick()
            compose.onNodeWithTag("label-SILENCE").assertIsDisplayed()
            compose.onNodeWithTag("close-notification").performClick()
            compose.onNodeWithTag("group-example.chat").performClick()
            compose.waitUntil(5_000) { !shown("Older") }
            flipInSettings(R.string.group_by_app)
            compose.waitUntil(5_000) { shown("Older") }
            compose.onNodeWithTag("group-example.chat").assertDoesNotExist()
        } finally {
            prefs.edit().remove("groupApps").commit()
            runBlocking { dao.clearAll() }
        }
    }

    /** The date of the next day must never cover a row while a group opens or closes. */
    @Test fun dayTitleStaysClearOfAnimatedRows() {
        val prefs = ctx.getSharedPreferences("sonara", 0)
        prefs.edit().remove("groupApps").commit()
        val dao = Db.get(ctx).notifDao()
        val noon = java.time.LocalDate.now().atTime(12, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        fun row(pkg: String, text: String, time: Long) = NotifRecord(pkg = pkg, appLabel = "App", title = "",
            text = text, postedAt = time, verdict = Action.ALLOW, verdictSource = "QA")
        runBlocking {
            dao.clearAll()
            dao.insertAll((1..4).map { row("example.chat", "Today $it", noon - it) } +
                (1..2).map { row("example.bank$it", "Before $it", noon - 86_400_000L - it) })
        }
        val yesterday = AppLanguage.string(R.string.yesterday)
        fun bounds(text: String) = compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().map { it.boundsInRoot }
        try {
            compose.openTab("notifications")
            compose.waitUntil(5_000) { bounds(yesterday).isNotEmpty() && bounds("Before").size == 2 }
            compose.mainClock.autoAdvance = false
            repeat(2) { turn ->
                compose.onNodeWithTag("group-example.chat").performClick()
                repeat(40) { frame ->
                    compose.mainClock.advanceTimeByFrame()
                    val day = bounds(yesterday).single()
                    for (other in bounds("Today ") + bounds("Before "))
                        assertFalse("turn $turn frame $frame: $day covers $other", day.overlaps(other))
                }
            }
        } finally {
            compose.mainClock.autoAdvance = true
            runBlocking { dao.clearAll() }
        }
    }

    @Test fun rowsAreOrderedByTime() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(ctx, Db::class.java).build()
        try {
            val dao = db.notifDao()
            fun row(time: Long) = NotifRecord(pkg = "example", appLabel = "QA", title = "", text = "$time", postedAt = time,
                verdict = Action.ALLOW, verdictSource = "ML? · QA")
            // The last two rows come from an older backup.
            dao.insertAll(listOf(300L, 400L, 400L, 100L, 200L).map(::row))
            val expected = listOf(400L, 400L, 300L, 200L, 100L)
            val rows = dao.filtered(null, null, 0, false, false, false).first()
            assertEquals(expected, rows.map { it.postedAt })
            assertEquals(expected, dao.recent(false, 10).first().map { it.postedAt })
            assertEquals(expected, dao.pendingReview().first().map { it.postedAt })
            // Paging must not skip or repeat rows with the same time.
            val paged = mutableListOf(rows.first())
            do {
                val last = paged.last()
                val next = dao.olderPage(null, 0, false, false, false, last.postedAt, last.id, 1)
                paged += next
            } while (next.isNotEmpty())
            assertEquals(rows, paged)
        } finally { db.close() }
    }
}
