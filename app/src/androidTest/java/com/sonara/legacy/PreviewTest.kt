package com.sonara.legacy

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.sonara.legacy.ui.MainActivity
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

class PreviewTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun systemToneCanBePreviewed() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        assumeTrue(ctx.packageName.endsWith(".qa110"))
        compose.onNodeWithTag("nav-3").performClick()
        compose.onNodeWithText("Звук").performScrollTo().performClick()
        compose.waitUntil(5000) { compose.onAllNodesWithText("Системний звук телефона", substring = true).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Системний звук телефона", substring = true).performScrollTo().assertHasClickAction()
        compose.onNodeWithText("Прослухати мелодію").performScrollTo().assertHasClickAction()
        if (InstrumentationRegistry.getArguments().getString("audible") == "true") {
            val player = com.sonara.legacy.service.Sounder
            try {
                compose.onNodeWithText("Прослухати мелодію").performClick()
                compose.waitUntil(3000) { player.preview.value == "settings" && player.routedOutput() != null }
                InstrumentationRegistry.getInstrumentation().sendStatus(2, android.os.Bundle().apply {
                    putString("stream", "System sound routed=${player.routedOutput()}")
                })
                compose.waitUntil(18000) { player.preview.value == null }
                compose.onNodeWithText("Прослухати мелодію").assertIsDisplayed()
            } finally { player.stopPreview() }
        }
    }
}
