package com.sonara.legacy

import com.sonara.legacy.logic.Modes
import com.sonara.legacy.logic.NotificationAudio
import org.junit.Assert.assertEquals
import org.junit.Test

class NotificationAudioTest {
    @Test fun customBeforeGlobal() {
        assertEquals(listOf("telegram", "default"), NotificationAudio.sources("telegram", "default"))
        assertEquals(listOf("sms"), NotificationAudio.sources("sms", ""))
        assertEquals(listOf("default"), NotificationAudio.sources("", "default"))
        assertEquals(emptyList<String>(), NotificationAudio.sources("", ""))
    }

    @Test fun customMirrorNeverPlaysBothSounds() {
        assertEquals(NotificationAudio(true, false, true, false),
            NotificationAudio.resolve(Modes.NORMAL, "SOUND", true, true, true))
        assertEquals(NotificationAudio(true, true, false, false),
            NotificationAudio.resolve(Modes.NORMAL, "SOUND", true, true, false))
    }

    @Test fun quietModesAndCooldown() {
        for (mirror in listOf(false, true)) {
            assertEquals(NotificationAudio(false, false, false, false),
                NotificationAudio.resolve(Modes.SILENT, "BOTH", mirror, true, true))
            assertEquals(NotificationAudio(false, false, false, true),
                NotificationAudio.resolve(Modes.VIBRATE, "SOUND", mirror, true, true))
            assertEquals(NotificationAudio(mirror, false, false, false),
                NotificationAudio.resolve(Modes.NORMAL, "BOTH", mirror, false, true))
            assertEquals(NotificationAudio(mirror, false, false, true),
                NotificationAudio.resolve(Modes.NORMAL, "VIBRATE", mirror, true, true))
        }
    }
}
