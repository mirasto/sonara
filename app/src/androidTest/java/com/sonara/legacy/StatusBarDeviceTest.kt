package com.sonara.legacy

import android.content.res.Configuration
import android.view.ContextThemeWrapper
import androidx.core.graphics.ColorUtils
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Test

class StatusBarDeviceTest {
    @Test fun lightTheme() = checkContrast(Configuration.UI_MODE_NIGHT_NO)
    @Test fun darkTheme() = checkContrast(Configuration.UI_MODE_NIGHT_YES)

    private fun checkContrast(mode: Int) {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val config = Configuration(app.resources.configuration)
        config.uiMode = (config.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or mode
        val context = ContextThemeWrapper(app.createConfigurationContext(config), R.style.Theme_Sonara)
        val attrs = context.obtainStyledAttributes(intArrayOf(
            android.R.attr.statusBarColor, android.R.attr.windowLightStatusBar,
        ))
        try {
            val background = attrs.getColor(0, 0)
            val darkIcons = attrs.getBoolean(1, false)
            val brightness = ColorUtils.calculateLuminance(background)
            assertTrue(android.graphics.Color.alpha(background) == 255)
            assertTrue(if (mode == Configuration.UI_MODE_NIGHT_NO) darkIcons && brightness > 0.8
                else !darkIcons && brightness < 0.1)
        } finally {
            attrs.recycle()
        }
    }
}
