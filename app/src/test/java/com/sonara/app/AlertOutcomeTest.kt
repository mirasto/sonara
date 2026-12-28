package com.sonara.app

import com.sonara.app.logic.AlertOutcome
import com.sonara.app.logic.AlertPlan
import com.sonara.app.logic.BackgroundNotice
import com.sonara.app.logic.ChannelAlert
import com.sonara.app.logic.GroupAlert
import com.sonara.app.logic.Modes
import com.sonara.app.logic.PhoneRinger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AlertOutcomeTest {
    private fun plan(mode: String, night: Boolean = false, channel: ChannelAlert = ChannelAlert.SOUND,
                     ringer: PhoneRinger = PhoneRinger.NORMAL) = AlertPlan.of(mode, night, channel, ringer)

    @Test fun modesDecideFirst() {
        assertEquals(AlertPlan(true, false, AlertOutcome.SOUND), plan(Modes.NORMAL, night = true))
        assertEquals(AlertPlan(true, true, AlertOutcome.SOUND), plan(Modes.BOTH))
        assertEquals(AlertPlan(false, true, AlertOutcome.VIBRATION), plan(Modes.VIBRATE))
        assertEquals(AlertPlan(false, true, AlertOutcome.NIGHT_VIBRATION), plan(Modes.VIBRATE, night = true))
        for (channel in ChannelAlert.entries) for (ringer in PhoneRinger.entries) {
            assertEquals(AlertPlan(false, false, AlertOutcome.NIGHT), plan(Modes.SILENT, true, channel, ringer))
            assertEquals(AlertPlan(false, false, AlertOutcome.SILENT_MODE), plan(Modes.SILENT, false, channel, ringer))
        }
    }

    @Test fun silentChannelStaysSilent() {
        for (mode in listOf(Modes.NORMAL, Modes.BOTH, Modes.VIBRATE)) {
            val plan = plan(mode, channel = ChannelAlert.NONE)
            assertTrue(plan.silent)
            assertEquals(AlertOutcome.CHANNEL, plan.outcome)
            assertEquals(AlertOutcome.CHANNEL_VIBRATION.takeIf { mode != Modes.VIBRATE } ?: AlertOutcome.VIBRATION,
                plan(mode, channel = ChannelAlert.VIBRATION).outcome)
        }
    }

    @Test fun phoneRingerIsRespected() {
        for (mode in listOf(Modes.NORMAL, Modes.BOTH))
            assertEquals(AlertPlan(false, true, AlertOutcome.PHONE_VIBRATION), plan(mode, ringer = PhoneRinger.VIBRATE))
        assertEquals(AlertPlan(false, true, AlertOutcome.VIBRATION), plan(Modes.VIBRATE, ringer = PhoneRinger.VIBRATE))
        for (mode in listOf(Modes.NORMAL, Modes.BOTH, Modes.VIBRATE))
            assertEquals(AlertPlan(false, false, AlertOutcome.PHONE_SILENT), plan(mode, ringer = PhoneRinger.SILENT))
    }

    @Test fun channelSettings() {
        assertEquals(ChannelAlert.NONE, ChannelAlert.of(2, hasSound = true, vibrates = true))
        assertEquals(ChannelAlert.SOUND, ChannelAlert.of(3, hasSound = true, vibrates = false))
        assertEquals(ChannelAlert.VIBRATION, ChannelAlert.of(4, hasSound = false, vibrates = true))
        assertEquals(ChannelAlert.NONE, ChannelAlert.of(4, hasSound = false, vibrates = false))
    }

    @Test fun backgroundNotices() {
        fun matches(importance: Int, ongoing: Boolean = false, progress: Boolean = false) =
            BackgroundNotice.matches(importance, ongoing, progress)
        assertTrue(matches(1))
        assertTrue(matches(2, ongoing = true))
        assertTrue(matches(2, progress = true))
        // A silent chat message is still a message.
        assertFalse(matches(2))
        assertFalse(matches(3, ongoing = true, progress = true))
    }

    @Test fun failedSoundIsNotReportedAsSound() {
        val sound = plan(Modes.NORMAL)
        assertFalse(sound.silent)
        assertEquals(AlertOutcome.SOUND, sound.result(audible = true, played = true))
        assertEquals(AlertOutcome.VOLUME, sound.result(audible = false, played = true))
        assertEquals(AlertOutcome.FAILED, sound.result(audible = true, played = false))
        assertEquals(AlertOutcome.VIBRATION, plan(Modes.BOTH).result(audible = false, played = true))
        assertEquals(AlertOutcome.PHONE_VIBRATION,
            plan(Modes.NORMAL, ringer = PhoneRinger.VIBRATE).result(audible = true, played = false))
    }

    @Test fun appsCanMuteOneNotification() {
        // NotificationCompat.setSilent without a group of its own.
        assertTrue(GroupAlert.silent("silent", isSummary = false, behavior = 1))
        // Children of a real group still alert, because their summary may be empty.
        assertFalse(GroupAlert.silent("chat", isSummary = false, behavior = 1))
        assertFalse(GroupAlert.silent(null, isSummary = false, behavior = 0))
        assertTrue(GroupAlert.mutedSummary("chat", isSummary = true, behavior = 2))
        assertFalse(GroupAlert.mutedSummary("chat", isSummary = true, behavior = 0))
        assertFalse(GroupAlert.mutedSummary(null, isSummary = true, behavior = 2))
    }
}
