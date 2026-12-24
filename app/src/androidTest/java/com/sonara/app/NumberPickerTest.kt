package com.sonara.app

import android.database.MatrixCursor
import android.os.Bundle
import android.provider.CallLog.Calls
import android.util.Base64
import androidx.activity.compose.setContent
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.sonara.app.data.Action
import com.sonara.app.data.CallRule
import com.sonara.app.service.CallHistory
import com.sonara.app.service.RecentCall
import com.sonara.app.ui.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.io.ByteArrayOutputStream

/** Uses made-up calls only. Never reads the contacts or call history of the test phone. */
class NumberPickerTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext
    private val calls = listOf(
        RecentCall("+380441234567", "", 1_766_570_400_000, Calls.MISSED_TYPE),
        RecentCall("+48 123 456 789", "Приклад · Польща", 1_766_566_800_000, Calls.INCOMING_TYPE),
        RecentCall("0671234567", "Приклад · Майстер", 1_766_480_400_000, Calls.OUTGOING_TYPE),
        RecentCall("3700", "Приклад · Банк", 1_766_394_000_000, Calls.REJECTED_TYPE),
    )

    @Before fun onlyQa() = assumeTrue(app.packageName.endsWith(".qa110"))

    private fun shot(name: String) {
        if (InstrumentationRegistry.getArguments().getString("visual") != "true") return
        compose.waitForIdle()
        val source = compose.onNode(isDialog()).captureToImage().asAndroidBitmap()
        val bytes = ByteArrayOutputStream()
        android.graphics.Bitmap.createScaledBitmap(source, 540, source.height * 540 / source.width, true)
            .compress(android.graphics.Bitmap.CompressFormat.JPEG, 88, bytes)
        instrumentation.sendStatus(2, Bundle().apply {
            putString("preview_$name", Base64.encodeToString(bytes.toByteArray(), Base64.NO_WRAP))
        })
    }

    @Test fun historyKeepsLatestCallForEachUsableNumber() {
        val cursor = MatrixCursor(CallHistory.columns).apply {
            addRow(arrayOf("+380671234567", null, 30L, Calls.MISSED_TYPE, Calls.PRESENTATION_ALLOWED))
            addRow(arrayOf("", null, 25L, Calls.INCOMING_TYPE, Calls.PRESENTATION_RESTRICTED))
            addRow(arrayOf("0671234567", "Приклад", 20L, Calls.INCOMING_TYPE, Calls.PRESENTATION_ALLOWED))
            addRow(arrayOf("3700", null, 10L, Calls.INCOMING_TYPE, Calls.PRESENTATION_ALLOWED))
        }
        assertEquals(listOf("+380671234567" to 30L, "3700" to 10L), cursor.use(CallHistory::read).map { it.number to it.time })
    }

    @Test fun pickedNumberFillsTheForm() {
        val prefs = app.getSharedPreferences("sonara", 0)
        val old = prefs.getString("theme", "system")
        var picked by mutableStateOf<RecentCall?>(null)
        var theme by mutableStateOf("dark")
        try {
            compose.activity.setContent {
                SonaraTheme { key(theme) { HistorySheet(Result.success(calls), {}) { picked = it } } }
            }
            for (name in listOf("light", "dark")) {
                compose.runOnIdle { prefs.edit().putString("theme", name).apply(); theme = name }
                shot("history_$name")
            }
            compose.onNodeWithText("Приклад · Польща").performClick()
            compose.runOnIdle { assertEquals("+48 123 456 789", picked?.number) }
        } finally {
            prefs.edit().putString("theme", old).commit()
        }
    }

    @Test fun foreignNumberCanBeTypedAndSaved() {
        var saved: CallRule? = null
        compose.activity.setContent {
            SonaraTheme { NumberDialog(CallRule(pattern = "", action = Action.BLOCK), emptyList(), {}) { saved = it } }
        }
        compose.onNodeWithTag("number-from-contacts").assertIsDisplayed()
        compose.onNodeWithTag("number-from-history").assertIsDisplayed()
        shot("number_form")
        compose.onNodeWithTag("number-input").performTextInput("+")
        compose.onNodeWithTag("number-input").performTextInput("48123456789")
        compose.onNodeWithText("Зберегти").assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals("+48123456789", saved?.pattern) }
    }

    @Test fun contactsButtonOpensTheSystemPicker() {
        compose.activity.setContent {
            SonaraTheme { NumberDialog(CallRule(pattern = "", action = Action.BLOCK), emptyList(), {}) { } }
        }
        compose.onNodeWithTag("number-from-contacts").performClick()
        val automation = instrumentation.uiAutomation
        var opened = false
        val end = System.currentTimeMillis() + 5000
        while (!opened && System.currentTimeMillis() < end) {
            // Check only which app is in front, never its content.
            val front = automation.rootInActiveWindow?.packageName?.toString()
            opened = front != null && front != app.packageName
            if (!opened) Thread.sleep(100)
        }
        if (opened) automation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
        assertTrue(opened)
    }
}
