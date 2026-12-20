package com.sonara.legacy

import android.app.NotificationManager
import android.media.RingtoneManager
import androidx.test.platform.app.InstrumentationRegistry
import com.sonara.legacy.data.Action
import com.sonara.legacy.data.Prefs
import com.sonara.legacy.logic.Modes
import com.sonara.legacy.service.Sounder
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class NotificationDefaultsTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun systemSoundAndSilentMirror() {
        assumeTrue(context.packageName.endsWith(".qa14"))
        val prefs = Prefs.get(context)
        assertEquals(Action.ALLOW, prefs.defaultAction)
        assertEquals("", prefs.notifSoundUri)
        val actual = RingtoneManager.getActualDefaultRingtoneUri(context, RingtoneManager.TYPE_NOTIFICATION)
        assertEquals(actual, Sounder.candidates(context, "", false).firstOrNull())
        assertEquals("content://qa/app", Sounder.candidates(context, "content://qa/all", false, "content://qa/app").first().toString())
        Sounder.ensureChannel(context)
        val manager = context.getSystemService(NotificationManager::class.java)
        val channel = requireNotNull(manager.getNotificationChannel(Sounder.MIRROR_MUTED_CHANNEL))
        assertNull(channel.sound)
        assertFalse(channel.shouldVibrate())
        if (actual != null) try {
            assertTrue(Sounder.testNotif(context, volume = 0f))
        } finally { Sounder.stopPreview() }
    }

    @Test fun enablingSoundOverridesVibrationOnly() {
        assumeTrue(context.packageName.endsWith(".qa14"))
        val prefs = Prefs.get(context)
        val oldMode = prefs.quickMode
        val oldAlert = prefs.notifAlertMode
        val override = prefs.nightOverrideUntil
        try {
            prefs.notifAlertMode = "VIBRATE"
            Modes.applyManual(prefs, Modes.NORMAL)
            assertEquals("BOTH", prefs.notifAlertMode)
            assertEquals(Modes.NORMAL, Modes.effective(prefs))
        } finally {
            prefs.quickMode = oldMode
            prefs.notifAlertMode = oldAlert
            prefs.nightOverrideUntil = override
        }
    }
}
