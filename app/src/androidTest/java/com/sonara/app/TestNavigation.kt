package com.sonara.app

import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick

/** Open a bottom tab: home, notifications, control or settings. */
internal fun ComposeTestRule.openTab(id: String) = onNodeWithTag("nav-$id").performClick()

/** Open a part of the Control tab: apps, rules or calls. */
internal fun ComposeTestRule.openControl(part: String) {
    openTab("control")
    onNodeWithTag("control-$part").performClick()
}

/** Choose the app source on the Apps screen: installed, system or all. */
internal fun ComposeTestRule.chooseAppSource(source: String) {
    onNodeWithContentDescription("Сортування й видимість").performClick()
    onNodeWithTag("source-$source").performClick()
    onNodeWithTag("sheet-close").performClick()
}
