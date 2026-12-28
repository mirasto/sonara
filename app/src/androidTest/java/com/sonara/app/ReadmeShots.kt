package com.sonara.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Bundle
import android.util.Base64
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.sonara.app.data.*
import com.sonara.app.ui.MainActivity
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import java.io.ByteArrayOutputStream

/** README screenshots in English with made-up data. Opt in with -e readme true. Captures only the Compose surface. */
class ReadmeShots {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext
    private val enabled = app.packageName.endsWith(".qa110") &&
        InstrumentationRegistry.getArguments().getString("readme") == "true"
    private val language = AppLanguage.preference
    // Select the language before the rule starts the activity.
    init { if (enabled) AppLanguage.select(app, "en") }

    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    private fun shot(name: String, dialog: Boolean = false) {
        compose.waitForIdle()
        Thread.sleep(500) // Icons load outside the Compose clock.
        compose.waitForIdle()
        val screen = compose.onAllNodes(isRoot())[0].captureToImage().asAndroidBitmap().copy(Bitmap.Config.ARGB_8888, true)
        if (dialog) Canvas(screen).apply {
            drawColor(Color.argb(150, 0, 0, 0))
            val sheet = compose.onNode(isDialog()).captureToImage().asAndroidBitmap().copy(Bitmap.Config.ARGB_8888, false)
            drawBitmap(sheet, 0f, (screen.height - sheet.height).toFloat(), null)
        }
        val bytes = ByteArrayOutputStream()
        Bitmap.createScaledBitmap(screen, 720, screen.height * 720 / screen.width, true)
            .compress(Bitmap.CompressFormat.JPEG, 90, bytes)
        instrumentation.sendStatus(2, Bundle().apply {
            putString("preview_$name", Base64.encodeToString(bytes.toByteArray(), Base64.NO_WRAP))
        })
    }

    @Test fun capture() {
        assumeTrue(enabled)
        val prefs = app.getSharedPreferences("sonara", 0)
        val theme = prefs.getString("theme", "system")
        val db = Db.get(app)
        val now = System.currentTimeMillis()
        val gmail = "com.google.android.gm" to "Gmail"
        val calendar = "com.samsung.android.calendar" to "Calendar"
        val store = "com.android.vending" to "Play Store"
        val video = "com.google.android.youtube" to "YouTube"
        val maps = "com.google.android.apps.maps" to "Maps"
        fun row(minutes: Int, source: Pair<String, String>, title: String, text: String, verdict: String,
                label: String? = null, unsure: Boolean = false) =
            NotifRecord(pkg = source.first, appLabel = source.second, title = title, text = text,
                postedAt = now - minutes * 60_000L, verdict = verdict,
                verdictSource = if (unsure) "ML? · Unfamiliar text" else "ML · App pattern", userLabel = label)
        val rows = listOf(
            row(1, gmail, "Emma Carter", "Lunch on Friday? The new place is open", Action.ALLOW, Action.ALLOW),
            row(4, store, "Weekend sale", "Games up to 80% off until Sunday", Action.BLOCK, Action.BLOCK),
            row(9, calendar, "Dentist", "Tomorrow, 10:30", Action.ALLOW),
            row(14, gmail, "City Library", "Your reserved book is ready to pick up", Action.ALLOW, unsure = true),
            row(22, video, "New video", "How to repair a bicycle wheel", Action.SILENCE, Action.SILENCE),
            row(31, maps, "Traffic is light", "18 minutes to home", Action.SILENCE),
            row(38, gmail, "Project team", "Meeting notes are in the shared folder", Action.SILENCE, Action.ALLOW),
            row(47, store, "Apps updated", "5 apps were updated", Action.SILENCE),
            row(55, gmail, "Online shop", "Special offer: free delivery today", Action.BLOCK),
            row(63, calendar, "Mia's birthday", "Saturday, all day", Action.ALLOW, unsure = true),
            row(74, video, "Live now", "Evening concert stream", Action.SILENCE, Action.SILENCE),
            row(86, gmail, "Train tickets", "Your booking is confirmed", Action.ALLOW, Action.ALLOW),
            row(95, maps, "Rate your visit", "How was the coffee shop?", Action.BLOCK, Action.BLOCK),
        )
        try {
            runBlocking {
                db.notifDao().clearAll()
                db.ruleDao().clearSenders()
                db.notifDao().insertAll(rows.reversed()) // The list shows the last inserted row first.
                listOf(
                    SenderRule(pkg = gmail.first, pattern = "Emma Carter", inText = false, action = Action.ALLOW, hits = 12),
                    SenderRule(pkg = null, pattern = "special offer", inText = true, action = Action.BLOCK, hits = 34),
                    SenderRule(pkg = calendar.first, pattern = "birthday", inText = false, action = Action.ALLOW, hits = 3),
                    SenderRule(pkg = store.first, pattern = "updated", inText = false, action = Action.SILENCE, hits = 21),
                ).forEach { db.ruleDao().insertSenderRule(it) }
            }
            for (name in listOf("light", "dark")) {
                compose.runOnIdle { prefs.edit().putString("theme", name).putBoolean("groupApps", false).apply() }
                compose.openTab("notifications")
                compose.waitUntil(5000) { compose.onAllNodesWithText("Emma Carter").fetchSemanticsNodes().isNotEmpty() }
                shot("list_$name")
                compose.onNodeWithText("City Library").performClick()
                compose.onNodeWithText("Teach Sonara").assertIsDisplayed()
                shot("teach_$name", dialog = true)
                compose.onNodeWithTag("close-notification").performClick()
                compose.openControl("rules")
                shot("rules_$name")
            }
        } finally {
            prefs.edit().putString("theme", theme).remove("groupApps").commit()
            runBlocking { db.notifDao().clearAll(); db.ruleDao().clearSenders() }
            AppLanguage.select(app, language)
        }
    }
}
