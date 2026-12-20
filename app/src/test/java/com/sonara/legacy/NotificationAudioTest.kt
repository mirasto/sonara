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

    @Test fun mirrorOnlyAddsAVisualCopy() {
        for (mode in listOf("SOUND", "BOTH", "VIBRATE")) {
            val normal = NotificationAudio.resolve(Modes.NORMAL, mode, false, true)
            assertEquals(NotificationAudio(false, mode != "VIBRATE", mode != "SOUND"), normal)
            assertEquals(normal.copy(mirror = true), NotificationAudio.resolve(Modes.NORMAL, mode, true, true))
        }
    }

    @Test fun quietModesAndCooldown() {
        for (mirror in listOf(false, true)) {
            assertEquals(NotificationAudio(false, false, false),
                NotificationAudio.resolve(Modes.SILENT, "BOTH", mirror, true))
            assertEquals(NotificationAudio(false, false, true),
                NotificationAudio.resolve(Modes.VIBRATE, "SOUND", mirror, true))
            assertEquals(NotificationAudio(mirror, false, false),
                NotificationAudio.resolve(Modes.NORMAL, "BOTH", mirror, false))
        }
    }

    @Test fun modeNames() {
        assertEquals("Звук", Modes.label(Modes.NORMAL))
        assertEquals("Тиша", Modes.label(Modes.SILENT))
    }
}
