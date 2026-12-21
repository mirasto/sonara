package com.sonara.legacy

import android.graphics.Bitmap
import android.os.Bundle
import android.util.Base64
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.sonara.legacy.ui.MainActivity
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
        val source = (if (dialog) compose.onNode(isDialog()) else compose.onRoot()).captureToImage().asAndroidBitmap()
        val bytes = ByteArrayOutputStream()
        Bitmap.createScaledBitmap(source, 315, source.height * 315 / source.width, true)
            .compress(Bitmap.CompressFormat.JPEG, 88, bytes)
        instrumentation.sendStatus(2, Bundle().apply {
            putString("preview_$name", Base64.encodeToString(bytes.toByteArray(), Base64.NO_WRAP))
        })
    }

    @Test fun inspect() {
        val context = instrumentation.targetContext
        assumeTrue(context.packageName.endsWith(".qa15"))
        assumeTrue(InstrumentationRegistry.getArguments().getString("visual") == "true")
        val prefs = context.getSharedPreferences("sonara_legacy", 0)
        val old = prefs.getString("theme", "system")
        try {
            for (theme in listOf("light", "dark")) {
                compose.runOnIdle { prefs.edit().putString("theme", theme).apply() }
                compose.onNodeWithTag("nav-0").performClick()
                shot("archive_$theme")
                compose.onNodeWithTag("nav-2").performClick()
                shot("rules_$theme")
                compose.onNodeWithTag("nav-3").performClick()
                shot("settings_$theme")
                compose.onNodeWithText("Дозволи").performScrollTo().performClick()
                shot("permissions_$theme")
                compose.onNodeWithContentDescription("Назад").performClick()
                compose.onNodeWithText("Основні").performScrollTo().performClick()
                shot("general_$theme")
                compose.onNodeWithTag("open-sound").performScrollTo().performClick()
                shot("sound_$theme")
                compose.onNodeWithTag("nav-1").performClick()
                compose.onNode(hasSetTextAction()).performTextInput("Sonara")
                compose.waitUntil(20000) { compose.onAllNodesWithTag("editTone").fetchSemanticsNodes().isNotEmpty() }
                shot("apps_$theme")
                compose.onAllNodesWithTag("editTone").onFirst().performClick()
                compose.onNodeWithText("Зберегти").assertExists()
                shot("panel_$theme", dialog = true)
                compose.onNodeWithText("Вибрати аудіофайл").performScrollTo()
                shot("tones_$theme", dialog = true)
                compose.onNodeWithText("Скасувати").performScrollTo().performClick()
            }
        } finally { prefs.edit().putString("theme", old).apply() }
    }
}
