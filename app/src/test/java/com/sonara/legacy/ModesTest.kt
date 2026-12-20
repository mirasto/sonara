package com.sonara.legacy

import com.sonara.legacy.logic.Modes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class ModesTest {

    private fun at(hour: Int, minute: Int = 0) = hour * 60 + minute

    // Night intervals

    @Test
    fun nightCanCrossMidnight() {
        val start = at(23); val end = at(8)
        assertTrue(Modes.isNight(true, start, end, at(23, 0)))  // The start is inclusive
        assertTrue(Modes.isNight(true, start, end, at(23, 30)))
        assertTrue(Modes.isNight(true, start, end, at(0, 0)))   // Midnight
        assertTrue(Modes.isNight(true, start, end, at(7, 59)))  // Last minute
        assertFalse(Modes.isNight(true, start, end, at(8, 0)))  // The end is exclusive
        assertFalse(Modes.isNight(true, start, end, at(12, 0)))
        assertFalse(Modes.isNight(true, start, end, at(22, 59)))
    }

    @Test
    fun nightCanStartAtMidnight() {
        val start = at(0); val end = at(8)
        assertTrue(Modes.isNight(true, start, end, at(0, 0)))   // First minute
        assertTrue(Modes.isNight(true, start, end, at(0, 1)))
        assertTrue(Modes.isNight(true, start, end, at(7, 59)))  // Last minute
        assertFalse(Modes.isNight(true, start, end, at(8, 0)))
        assertFalse(Modes.isNight(true, start, end, at(23, 59)))
    }

    @Test
    fun disabledAndEmptyIntervalsAreInactive() {
        assertFalse(Modes.isNight(false, at(0), at(8), at(3)))
        assertFalse(Modes.isNight(true, at(8), at(8), at(8)))
    }

    // Mode priority

    @Test
    fun nightModeFollowsSchedule() {
        assertEquals(
            Modes.SILENT,
            Modes.effectiveOf(night = true, manualOverride = false, nightMode = Modes.SILENT, quickMode = Modes.NORMAL)
        )
    }

    @Test
    fun manualSelectionOverridesNight() {
        assertEquals(
            Modes.NORMAL,
            Modes.effectiveOf(night = true, manualOverride = true, nightMode = Modes.SILENT, quickMode = Modes.NORMAL)
        )
    }

    @Test
    fun daytimeUsesManualMode() {
        assertEquals(
            Modes.VIBRATE,
            Modes.effectiveOf(night = false, manualOverride = false, nightMode = Modes.SILENT, quickMode = Modes.VIBRATE)
        )
    }

    // End of the night interval

    private fun millisAt(hour: Int, minute: Int): Long =
        Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

    private fun hourOf(millis: Long): Int =
        Calendar.getInstance().apply { timeInMillis = millis }.get(Calendar.HOUR_OF_DAY)

    @Test
    fun nightEndsTodayIfEndIsAhead() {
        val now = millisAt(2, 0)
        val end = Modes.nightEndAt(at(8), now)
        assertTrue("End time must be in the future", end > now)
        assertEquals(8, hourOf(end))
        assertEquals(6 * 60 * 60 * 1000L, end - now) // Exactly six hours
    }

    @Test
    fun nightEndsTomorrowIfEndHasPassed() {
        val now = millisAt(23, 30)
        val end = Modes.nightEndAt(at(8), now)
        assertTrue(end > now)
        assertEquals(8, hourOf(end))
        assertEquals(8 * 60 * 60 * 1000L + 30 * 60 * 1000L, end - now) // 8 hours 30 minutes
    }

    @Test
    fun overrideExpiresByEndOfNight() {
        val now = millisAt(0, 30)
        val end = Modes.nightEndAt(at(8), now)
        assertTrue(end - now <= 8 * 60 * 60 * 1000L)
    }

    @Test
    fun timeUsesTwoDigitFields() {
        assertEquals("00:00", Modes.formatTime(0))
        assertEquals("08:05", Modes.formatTime(at(8, 5)))
        assertEquals("23:59", Modes.formatTime(at(23, 59)))
    }
}
