package com.sonara.app

import android.app.NotificationManager
import android.media.RingtoneManager
import androidx.test.platform.app.InstrumentationRegistry
import com.sonara.app.data.Prefs
import com.sonara.app.logic.Modes
import com.sonara.app.service.Sounder
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class NotificationDefaultsTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun systemSoundAndSilentTestChannel() {
        assumeTrue(context.packageName.endsWith(".qa110"))
        val prefs = Prefs.get(context)
        assertEquals("", prefs.notifSoundUri)
        val actual = RingtoneManager.getActualDefaultRingtoneUri(context, RingtoneManager.TYPE_NOTIFICATION)
        assertEquals(actual, Sounder.candidates(context, "", false).firstOrNull())
        assertEquals("content://qa/app", Sounder.candidates(context, "content://qa/all", false, "content://qa/app").first().toString())
        Sounder.ensureChannel(context)
        val manager = context.getSystemService(NotificationManager::class.java)
        val channel = requireNotNull(manager.getNotificationChannel(Sounder.TEST_CHANNEL))
        assertNull(channel.sound)
        assertFalse(channel.shouldVibrate())
        if (actual != null) try {
            assertTrue(Sounder.testNotif(context, volume = 0f))
        } finally { Sounder.stopPreview() }
    }

    @Test fun callsUseSelectedToneThenSystemDefault() {
        val type = RingtoneManager.TYPE_RINGTONE
        val actual = RingtoneManager.getActualDefaultRingtoneUri(context, type)
        val custom = android.net.Uri.parse("content://qa/call")
        val sources = Sounder.candidates(context, custom.toString(), ring = true).toList()
        assertEquals(custom, sources.first())
        assertEquals(actual, sources.getOrNull(1))
        assertEquals(actual, Sounder.candidates(context, "", ring = true).firstOrNull())
        @Suppress("DEPRECATION")
        val selected = com.sonara.app.ui.ringPickerIntent(type, "", "QA")
            .getParcelableExtra<android.net.Uri>(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI)
        assertEquals(RingtoneManager.getDefaultUri(type), selected)
    }

    @Test fun pickerSelectsAndroidDefaultUnlessOverridden() {
        val type = RingtoneManager.TYPE_NOTIFICATION
        val system = RingtoneManager.getDefaultUri(type)
        val custom = android.net.Uri.parse("content://qa/app")
        @Suppress("DEPRECATION")
        fun selected(value: String) = com.sonara.app.ui.ringPickerIntent(type, value, "QA")
            .getParcelableExtra<android.net.Uri>(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI)
        assertEquals(system, selected(""))
        assertEquals(custom, selected(custom.toString()))
        assertNull(selected("file:///qa/tone.mp3"))
    }

    @Test fun enablingSoundOverridesVibrationOnly() {
        assumeTrue(context.packageName.endsWith(".qa110"))
        val prefs = Prefs.get(context)
        val oldMode = prefs.quickMode
        val oldAlert = prefs.notifAlertMode
        val override = prefs.nightOverrideUntil
        try {
            prefs.notifAlertMode = "VIBRATE"
            Modes.applyManual(prefs, Modes.NORMAL)
            assertEquals("SOUND", prefs.notifAlertMode)
            assertEquals(Modes.NORMAL, Modes.effective(prefs))
        } finally {
            prefs.quickMode = oldMode
            prefs.notifAlertMode = oldAlert
            prefs.nightOverrideUntil = override
        }
    }
}
