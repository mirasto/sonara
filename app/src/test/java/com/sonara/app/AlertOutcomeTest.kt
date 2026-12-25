package com.sonara.app

import com.sonara.app.logic.AlertOutcome
import com.sonara.app.logic.Modes
import com.sonara.app.logic.NotificationAudio
import org.junit.Assert.assertEquals
import org.junit.Test

class AlertOutcomeTest {
    private fun of(mode: String, night: Boolean = false, audible: Boolean = true, played: Boolean = true) =
        AlertOutcome.of(NotificationAudio.resolve(mode, true), night, audible, played)

    @Test fun explainsWhyThereWasNoSound() {
        assertEquals(AlertOutcome.NIGHT, of(Modes.SILENT, night = true, played = false))
        assertEquals(AlertOutcome.SILENT_MODE, of(Modes.SILENT, played = false))
        assertEquals(AlertOutcome.VOLUME, of(Modes.NORMAL, audible = false))
        assertEquals(AlertOutcome.FAILED, of(Modes.NORMAL, played = false))
    }

    @Test fun reportsSoundAndVibration() {
        assertEquals(AlertOutcome.SOUND, of(Modes.NORMAL, night = true))
        assertEquals(AlertOutcome.SOUND, of(Modes.BOTH))
        assertEquals(AlertOutcome.VIBRATION, of(Modes.BOTH, audible = false))
        assertEquals(AlertOutcome.NIGHT_VIBRATION, of(Modes.VIBRATE, night = true, played = false))
    }
}
