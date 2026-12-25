package com.sonara.app

import com.sonara.app.logic.Modes
import com.sonara.app.logic.NotificationAudio
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationAudioTest {
    @Test fun customBeforeGlobal() {
        assertEquals(listOf("telegram", "default"), NotificationAudio.sources("telegram", "default"))
        assertEquals(listOf("sms"), NotificationAudio.sources("sms", ""))
        assertEquals(listOf("default"), NotificationAudio.sources("", "default"))
        assertEquals(emptyList<String>(), NotificationAudio.sources("", ""))
    }

    @Test fun fourModes() {
        assertEquals(NotificationAudio(true, false), NotificationAudio.resolve(Modes.NORMAL, true))
        assertEquals(NotificationAudio(true, true), NotificationAudio.resolve(Modes.BOTH, true))
        assertEquals(NotificationAudio(false, true), NotificationAudio.resolve(Modes.VIBRATE, true))
        assertEquals(NotificationAudio(false, false), NotificationAudio.resolve(Modes.SILENT, true))
    }

    @Test fun cooldownMutesEveryMode() {
        for (mode in Modes.choices)
            assertEquals(NotificationAudio(false, false), NotificationAudio.resolve(mode, false))
    }

    @Test fun readsDecibelsAndSamsungAmplitudes() {
        assertEquals(1f, NotificationAudio.amplitude(0f, 0f), 0f)
        assertEquals(.1f, NotificationAudio.amplitude(-20f, 0f), .0001f)
        assertEquals(0f, NotificationAudio.amplitude(Float.NEGATIVE_INFINITY, 0f), 0f)
        assertEquals(.0891f, NotificationAudio.amplitude(.0891f, .5309f), 0f)
        assertEquals(0f, NotificationAudio.amplitude(0f, 1f), 0f)
    }

    // Values measured on a Galaxy A55 for volumes 1 to 15.
    private val notification = listOf(.0178f, .0224f, .0282f, .0355f, .0447f, .0562f, .0708f, .0891f,
        .1122f, .1413f, .1778f, .2239f, .2818f, .3758f, .5309f)
    private val ring = listOf(.0035f, .0056f, .01f, .0178f, .0316f, .0562f, .0708f, .0891f,
        .1122f, .1413f, .1778f, .2239f, .2818f, .4467f, 1f)

    @Test fun everyVolumePairMatchesNotificationVolume() {
        for (wanted in notification) for (actual in ring) {
            val gain = NotificationAudio.matchGain(wanted, actual)
            val boost = NotificationAudio.boostMb(gain)
            val result = actual * gain.coerceAtMost(1f) * Math.pow(10.0, boost / 2000.0).toFloat()
            if (boost < NotificationAudio.MAX_BOOST_MB) assertEquals(wanted, result, wanted * .01f)
            else assertTrue(result <= wanted * 1.01f)
        }
    }

    @Test fun unknownLevelsKeepTheRingVolume() {
        assertEquals(1f, NotificationAudio.matchGain(Float.NaN, .5f), 0f)
        assertEquals(1f, NotificationAudio.matchGain(.5f, 0f), 0f)
        assertEquals(0, NotificationAudio.boostMb(1f))
    }

    @Test fun modeNames() {
        assertEquals("Sound", Modes.label(Modes.NORMAL))
        assertEquals("Silent", Modes.label(Modes.SILENT))
    }
}
