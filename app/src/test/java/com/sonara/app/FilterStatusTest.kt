package com.sonara.app

import com.sonara.app.logic.FilterStatus
import org.junit.Assert.assertEquals
import org.junit.Test

class FilterStatusTest {
    private fun status(
        enabled: Boolean = true,
        connected: Boolean = true,
        quietMode: Boolean = false,
        controlsSound: Boolean = true,
        systemDndActive: Boolean = true,
        night: Boolean = false,
    ) = FilterStatus.resolve(enabled, connected, quietMode, controlsSound, systemDndActive, night)

    @Test
    fun showsActiveAndNightModesWhileSonaraControlsSound() {
        assertEquals(FilterStatus.ACTIVE, status())
        assertEquals(FilterStatus.NIGHT, status(night = true))
    }

    @Test
    fun pausedReplacementTakesPriorityOverNightMode() {
        assertEquals(FilterStatus.PAUSED, status(controlsSound = false, systemDndActive = false))
        assertEquals(FilterStatus.PAUSED, status(controlsSound = false, systemDndActive = false, night = true))
    }

    @Test
    fun doesNotOfferToResumeOverAnotherDndMode() {
        assertEquals(FilterStatus.OTHER_DND, status(controlsSound = false, systemDndActive = true))
    }

    @Test
    fun serviceAndQuietStatesTakePriority() {
        assertEquals(FilterStatus.OFF, status(enabled = false, connected = false, quietMode = true))
        assertEquals(FilterStatus.DISCONNECTED, status(connected = false, quietMode = true))
        assertEquals(FilterStatus.DO_NOT_DISTURB, status(quietMode = true, controlsSound = false))
    }
}
