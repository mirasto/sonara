package com.sonara.app

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.sonara.app.data.Action
import com.sonara.app.logic.ContentMode
import com.sonara.app.logic.LearningState
import com.sonara.app.logic.Modes
import com.sonara.app.ui.MainActivity
import com.sonara.app.ui.actionName
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

class LanguageTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private val app = InstrumentationRegistry.getInstrumentation().targetContext

    private fun waitForTab(label: String) {
        compose.waitUntil(10000) {
            compose.onAllNodes(hasTestTag("nav-settings") and hasText(label)).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun select(code: String, tab: String) {
        compose.onNodeWithTag("language-$code").performScrollTo().performClick()
        waitForTab(tab)
        compose.onNodeWithTag("nav-settings").assertIsSelected()
        compose.onNodeWithTag("language-$code").performScrollTo().assertIsSelected()
    }

    @Test fun switchLanguageAndReopen() {
        assumeTrue(app.packageName == "com.sonara.app.qa110")
        val original = AppLanguage.preference
        val initialLocale = app.resources.configuration.locales[0]
        try {
            compose.openTab("settings")
            compose.onNode(hasSetTextAction()).performTextReplacement("Language")
            // Language lives in Appearance, and the search leads there.
            compose.onNodeWithText("Оформлення").performScrollTo().performClick()
            select("en", "Settings")
            assertEquals("en", compose.activity.resources.configuration.locales[0].language)
            assertEquals("Quiet", actionName(Action.SILENCE))
            assertEquals("Vibrate", Modes.label(Modes.VIBRATE))
            assertEquals("Learning", LearningState.LEARNING.title)
            assertEquals("All words", ContentMode.ALL.label)
            assertEquals("Show · 2", AppLanguage.string(R.string.show_count, 2))
            // Re-read the saved choice through the same path as a fresh application.
            AppLanguage.initialize(app)
            assertEquals("en", AppLanguage.code)
            compose.activityRule.scenario.recreate()
            waitForTab("Settings")
            compose.onNodeWithContentDescription("Back").performClick()
            compose.onNode(hasSetTextAction()).performScrollTo().performTextReplacement("help")
            compose.onNodeWithText("How Sonara works").performScrollTo().performClick()
            compose.onNodeWithText("Do I need to label every notification?").performScrollTo().performClick()
            compose.onNodeWithText("A question mark", substring = true).performScrollTo().assertIsDisplayed()
            compose.onNodeWithContentDescription("Back").performClick()
            compose.openTab("notifications")
            compose.onNodeWithContentDescription("Filters").performClick()
            compose.onNodeWithText("Needs a label").performScrollTo().assertIsDisplayed()
            compose.onNodeWithText("Show · ", substring = true).performClick()
            compose.openControl("apps")
            compose.onNodeWithText("Search apps").assertIsDisplayed()
            compose.openControl("rules")
            compose.onNodeWithText("Create rule").performScrollTo().performClick()
            compose.onNodeWithText("When it applies").performScrollTo().assertIsDisplayed()
            compose.onNodeWithText("Cancel").assertIsDisplayed().performClick()
            compose.openTab("settings")
            compose.onNode(hasSetTextAction()).performScrollTo().performTextReplacement("Мова")
            compose.onNodeWithText("Appearance").performScrollTo().performClick()
            select("uk", "Налаштування")
            assertEquals("uk", compose.activity.resources.configuration.locales[0].language)
            assertEquals("Тихо", actionName(Action.SILENCE))
            assertEquals("Навчається", LearningState.LEARNING.title)
            assertEquals("Усі слова", ContentMode.ALL.label)
            val automatic = if (initialLocale.language == "uk") "uk" else "en"
            select("system", if (automatic == "uk") "Налаштування" else "Settings")
            AppLanguage.initialize(app)
            assertEquals("system", AppLanguage.preference)
            assertEquals(automatic, AppLanguage.code)
            assertEquals(initialLocale, app.resources.configuration.locales[0])
        } finally {
            AppLanguage.select(app, original)
            com.sonara.app.service.Sounder.refreshChannels(app)
        }
    }
}
