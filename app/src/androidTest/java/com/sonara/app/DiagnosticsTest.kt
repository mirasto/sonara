package com.sonara.app

import android.app.NotificationManager
import android.content.Context
import androidx.test.platform.app.InstrumentationRegistry
import com.sonara.app.data.Action
import com.sonara.app.data.Db
import com.sonara.app.logic.RuleEngine
import com.sonara.app.service.Diagnostics
import com.sonara.app.service.Sounder
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.Assume.assumeTrue

class DiagnosticsTest {
    @Test fun systemRingtonePreview() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assumeTrue(context.packageName.endsWith(".qa110"))
        val audio = context.getSystemService(android.media.AudioManager::class.java)
        val stream = android.media.AudioManager.STREAM_RING
        val initial = audio.getStreamVolume(stream)
        try {
            assertTrue(Sounder.testCall(context, volume = 0f))
            val until = android.os.SystemClock.elapsedRealtime() + 2000
            fun ringing() = audio.activePlaybackConfigurations.any {
                it.audioAttributes.usage == android.media.AudioAttributes.USAGE_NOTIFICATION_RINGTONE &&
                    it.audioAttributes.volumeControlStream == stream
            }
            while (!ringing() && android.os.SystemClock.elapsedRealtime() < until) Thread.sleep(50)
            assertTrue(ringing())
        } finally {
            Sounder.stopPreview()
        }
        assertEquals(initial, audio.getStreamVolume(stream))
    }

    @Test fun reportAndReset() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assumeTrue(context.packageName.endsWith(".qa110"))
        Diagnostics.clear()
        Diagnostics.record(com.sonara.app.logic.Event.PROCESSED, 7)
        Diagnostics.record(com.sonara.app.logic.Event.FALLBACK)
        val data = Diagnostics.snapshot()
        assertEquals("1", data.values["Резервна мелодія"])
        val file = java.io.File(context.cacheDir, "report.txt")
        assertTrue(Diagnostics.export(android.net.Uri.fromFile(file), data))
        assertTrue(file.readText().contains("PROCESSED 7"))
        file.delete()
        Diagnostics.clear()
        assertTrue(Diagnostics.snapshot().events.isEmpty())
    }

    @Test fun draftDoesNotCountAsTraffic() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assumeTrue(context.packageName.endsWith(".qa110"))
        val pkg = "android"
        val db = Db.get(context)
        val initial = db.notifDao().allRecords().size
        val counters = Diagnostics.snapshot().values
        val engine = RuleEngine(context)
        assertEquals(Action.BLOCK, engine.preview(pkg, Action.BLOCK).action)
        val prefs = com.sonara.app.data.Prefs.get(context)
        val before = prefs.testNotifications
        val oldMute = prefs.mutedUntil(pkg)
        val manager = context.getSystemService(NotificationManager::class.java)
        try {
            prefs.testNotifications = false
            assertEquals(AppLanguage.string(R.string.test_notifications_are_off), Sounder.testApp(context, pkg, "QA", Action.SILENCE, ""))
            prefs.testNotifications = true
            val blocked = Sounder.testApp(context, pkg, "QA", Action.BLOCK, "")
            if (!manager.areNotificationsEnabled()) {
                assertEquals(AppLanguage.string(R.string.allow_sonara_to_show_notifications), blocked)
                assertTrue(manager.activeNotifications.isEmpty())
                assertEquals(initial, db.notifDao().allRecords().size)
                return@runBlocking
            }
            assertTrue(blocked.startsWith(AppLanguage.string(R.string.blocked)))
            assertTrue(manager.activeNotifications.isEmpty())
            Sounder.testApp(context, pkg, "QA", Action.SILENCE, "")
            val notification = kotlinx.coroutines.withTimeout(4000) {
                while (manager.activeNotifications.isEmpty()) kotlinx.coroutines.delay(50)
                manager.activeNotifications.single()
            }
            assertEquals(Sounder.TEST_CHANNEL, notification.notification.channelId)
            assertEquals(context.packageName, notification.packageName)
            assertNotNull(notification.notification.getLargeIcon())
            assertTrue(notification.notification.extras.getCharSequence(android.app.Notification.EXTRA_TITLE).toString().contains(AppLanguage.string(R.string.app_test_title, "QA")))
            manager.cancel(notification.id)
            prefs.muteUntil(pkg, System.currentTimeMillis() + 60000)
            val muted = Sounder.testApp(context, pkg, "QA", Action.ALLOW, "")
            assertEquals(AppLanguage.string(R.string.test_result, AppLanguage.string(R.string.action_quiet)), muted)
            manager.activeNotifications.filter { it.notification.channelId == Sounder.TEST_CHANNEL }.forEach { manager.cancel(it.id) }
            assertEquals(initial, db.notifDao().allRecords().size)
            val key = AppLanguage.string(R.string.notifications_processed)
            assertEquals(counters[key], Diagnostics.snapshot().values[key])
        } finally {
            prefs.testNotifications = before
            prefs.muteUntil(pkg, oldMute)
        }
    }
}
