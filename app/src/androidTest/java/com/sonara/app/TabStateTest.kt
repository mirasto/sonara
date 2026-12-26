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
