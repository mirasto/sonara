package com.sonara.app

import android.graphics.Bitmap
import com.sonara.app.data.*
import kotlinx.coroutines.runBlocking
import android.os.Bundle
import android.util.Base64
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.sonara.app.ui.MainActivity
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import java.io.ByteArrayOutputStream

/** Explicit local QA only. Capture the Compose surface, never other windows or the system UI. */
class VisualProbe {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private fun shot(name: String, dialog: Boolean = false) {
        compose.waitForIdle()
        val source = (if (dialog) compose.onAllNodes(isDialog()).onLast() else compose.onRoot()).captureToImage().asAndroidBitmap()
        val bytes = ByteArrayOutputStream()
        Bitmap.createScaledBitmap(source, 540, source.height * 540 / source.width, true)
            .compress(Bitmap.CompressFormat.JPEG, 88, bytes)
        instrumentation.sendStatus(2, Bundle().apply {
            putString("preview_$name", Base64.encodeToString(bytes.toByteArray(), Base64.NO_WRAP))
        })
    }

    @Test fun inspect() {
        val context = instrumentation.targetContext
        assumeTrue(context.packageName.endsWith(".qa110"))
        assumeTrue(InstrumentationRegistry.getArguments().getString("visual") == "true")
        val prefs = context.getSharedPreferences("sonara", 0)
        val old = prefs.getString("theme", "system")
        val dao = Db.get(context).notifDao()
        val now = System.currentTimeMillis()
        val sample = (0..14).map { i ->
            val action = listOf(Action.ALLOW, Action.SILENCE, Action.BLOCK)[i % 3]
            NotifRecord(pkg = "android", appLabel = "Чат", title = "Група $i",
                text = "Приклад повідомлення для перевірки оформлення",
                postedAt = now - (15 - i) * 60000L, verdict = action, verdictSource = if (i % 4 == 1) "ML? QA" else "QA",
                // Agreed, corrected and uncertain rows.
                userLabel = when {
                    i % 2 == 0 -> action
                    i % 4 == 3 -> if (action == Action.ALLOW) Action.BLOCK else Action.ALLOW
                    else -> null
                })
        }
        try {
            runBlocking { dao.insertAll(sample + sample.last()) }
            for (theme in listOf("light", "dark")) {
                compose.runOnIdle { prefs.edit().putString("theme", theme).putBoolean("callsEnabled", true)
                    .putBoolean("groupApps", true).apply() }
                compose.openTab("notifications")
                compose.waitUntil(5000) { compose.onAllNodesWithTag("group-android").fetchSemanticsNodes().isNotEmpty() }
                shot("group_closed_$theme")
                compose.onNodeWithTag("group-android").performClick()
                shot("group_open_$theme")
                compose.onNodeWithTag("group-android").performClick()
                compose.runOnIdle { prefs.edit().putBoolean("groupApps", false).apply() }
                compose.waitUntil(5000) { compose.onAllNodesWithText("×2 ", substring = true).fetchSemanticsNodes().isNotEmpty() }
                shot("archive_$theme")
                compose.onNodeWithText("×2 ", substring = true).performClick()
                shot("labels_$theme", dialog = true)
                compose.onNodeWithTag("notification-rule").performClick()
                compose.waitUntil(5000) { compose.onAllNodesWithText("Підходить минулих", substring = true).fetchSemanticsNodes().isNotEmpty() }
                shot("editor_$theme", dialog = true)
                compose.onNodeWithText("Скасувати").performClick()
                compose.onNodeWithTag("label-ALLOW").performClick()
                compose.onNodeWithTag("close-notification").performClick()
                compose.onNodeWithText("Група 11").performClick()
                shot("corrected_$theme", dialog = true)
                compose.onNodeWithTag("close-notification").performClick()
                compose.openControl("rules")
                shot("rules_$theme")
                compose.openTab("home")
                shot("home_$theme")
                compose.openTab("settings")
                shot("settings_$theme")
                compose.onNodeWithText("Оформлення").performScrollTo().performClick()
                shot("appearance_$theme")
                compose.onNodeWithContentDescription("Назад").performClick()
                compose.onNodeWithText("Дозволи").performScrollTo().performClick()
                shot("permissions_$theme")
                compose.onNodeWithContentDescription("Назад").performClick()
                compose.onNodeWithText("Машинне навчання").performScrollTo().performClick()
                compose.onNodeWithText("Перебудувати модель").assertDoesNotExist()
                compose.onNodeWithText("Скинути навчання").performScrollTo().assertIsDisplayed()
                shot("learning_$theme")
                compose.onNodeWithContentDescription("Назад").performClick()
                compose.onNodeWithText("Звук").performScrollTo().performClick()
                shot("sound_$theme")
                compose.openControl("apps")
                compose.onNode(hasSetTextAction()).performTextInput("Sonara")
                compose.waitUntil(20000) { compose.onAllNodesWithTag("editTone").fetchSemanticsNodes().isNotEmpty() }
                shot("apps_$theme")
                compose.onAllNodesWithTag("editTone").onFirst().performClick()
                compose.onNodeWithText("Зберегти").assertDoesNotExist()
                shot("panel_$theme", dialog = true)
                compose.onNodeWithText("Аудіо з телефона").performScrollTo()
                shot("tones_$theme", dialog = true)
                compose.onNodeWithContentDescription("Закрити").performClick()
            }
        } finally { runBlocking { dao.clearAll() }; prefs.edit().putString("theme", old).putBoolean("callsEnabled", false).remove("groupApps").apply() }
    }
}
