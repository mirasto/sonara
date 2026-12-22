package com.sonara.app

import com.sonara.app.logic.Modes
import com.sonara.app.logic.NotificationAudio
import org.junit.Assert.assertEquals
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

    @Test fun modeNames() {
        assertEquals("Sound", Modes.label(Modes.NORMAL))
        assertEquals("Silent", Modes.label(Modes.SILENT))
    }
}
