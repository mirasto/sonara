package com.sonara.legacy

import android.app.NotificationManager
import android.content.Context
import androidx.test.platform.app.InstrumentationRegistry
import com.sonara.legacy.data.Action
import com.sonara.legacy.data.Db
import com.sonara.legacy.logic.RuleEngine
import com.sonara.legacy.service.Diagnostics
import com.sonara.legacy.service.Sounder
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
        Diagnostics.record(com.sonara.legacy.logic.Event.PROCESSED, 7)
        Diagnostics.record(com.sonara.legacy.logic.Event.FALLBACK)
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
        val prefs = com.sonara.legacy.data.Prefs.get(context)
        prefs.testNotifications = false
        assertEquals("Тестові сповіщення вимкнено", Sounder.testApp(context, pkg, "QA", Action.SILENCE, ""))
        prefs.testNotifications = true
        val blocked = Sounder.testApp(context, pkg, "QA", Action.BLOCK, "")
        assertTrue(blocked.startsWith("Заблоковано"))
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        assertTrue(manager.activeNotifications.isEmpty())
        Sounder.testApp(context, pkg, "QA", Action.SILENCE, "")
        val notification = kotlinx.coroutines.withTimeout(4000) {
            while (manager.activeNotifications.isEmpty()) kotlinx.coroutines.delay(50)
            manager.activeNotifications.single()
        }
        assertEquals(Sounder.TEST_CHANNEL, notification.notification.channelId)
        assertEquals(context.packageName, notification.packageName)
        assertNotNull(notification.notification.getLargeIcon())
        assertTrue(notification.notification.extras.getCharSequence(android.app.Notification.EXTRA_TITLE).toString().contains("QA · Тест Sonara"))
        manager.cancel(notification.id)
        prefs.testNotifications = false
        assertEquals(initial, db.notifDao().allRecords().size)
        assertEquals(counters["Оброблено сповіщень"], Diagnostics.snapshot().values["Оброблено сповіщень"])
    }
}
