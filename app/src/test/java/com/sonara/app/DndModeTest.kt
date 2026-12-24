package com.sonara.app

import com.sonara.app.logic.DndMode
import com.sonara.app.logic.DndTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DndModeTest {

    @Test
    fun quietModeOverridesFilteringAndListenerState() {
        assertEquals(DndTarget.FULL_QUIET, DndMode.resolveTarget(false, false, true))
        assertEquals(DndTarget.FULL_QUIET, DndMode.resolveTarget(true, false, true))
        assertEquals(DndTarget.FULL_QUIET, DndMode.resolveTarget(false, true, true))
        assertEquals(DndTarget.FULL_QUIET, DndMode.resolveTarget(true, true, true))
    }

    @Test
    fun soundReplaceRequiresFilteringAndListenerWhenQuietIsOff() {
        assertEquals(DndTarget.SOUND_REPLACE, DndMode.resolveTarget(true, true, false))
        assertEquals(DndTarget.OFF, DndMode.resolveTarget(true, false, false))
        assertEquals(DndTarget.OFF, DndMode.resolveTarget(false, true, false))
        assertEquals(DndTarget.OFF, DndMode.resolveTarget(false, false, false))
    }

    @Test
    fun quietModeKeepsNotificationsWhenAndroidMutesSounds() {
        assertFalse(DndMode.hidesNotifications(quietModeEnabled = true, soundsMuted = true))
        assertTrue(DndMode.hidesNotifications(quietModeEnabled = true, soundsMuted = false))
        assertFalse(DndMode.hidesNotifications(quietModeEnabled = false, soundsMuted = false))
    }

    @Test
    fun suppressesOnlyRegularNotificationsInQuietMode() {
        assertTrue(DndMode.shouldSuppressNotification(true, false, false, false))
        assertFalse(DndMode.shouldSuppressNotification(false, false, false, false))
        assertFalse(DndMode.shouldSuppressNotification(true, true, false, false))
        assertFalse(DndMode.shouldSuppressNotification(true, false, true, false))
        assertFalse(DndMode.shouldSuppressNotification(true, false, false, true))
    }

    @Test
    fun clearsQuietModeOnlyWhenFilterChangesOutsideGraceWindow() {
        val filterAll = 1
        val filterPriority = 2
        assertTrue(DndMode.shouldClearQuietOnExternalChange(DndTarget.FULL_QUIET, filterAll, filterPriority, false))
        assertFalse(DndMode.shouldClearQuietOnExternalChange(DndTarget.FULL_QUIET, filterAll, filterPriority, true))
        assertFalse(DndMode.shouldClearQuietOnExternalChange(DndTarget.FULL_QUIET, filterPriority, filterPriority, false))
        assertFalse(DndMode.shouldClearQuietOnExternalChange(DndTarget.SOUND_REPLACE, filterAll, filterPriority, false))
        assertFalse(DndMode.shouldClearQuietOnExternalChange(null, filterAll, filterPriority, false))
    }

    @Test
    fun externalQuietExitCancelsSoundReplacementRequest() {
        assertFalse(DndMode.keepSoundReplacementRequest(requested = true, quietEndedExternally = true))
        assertTrue(DndMode.keepSoundReplacementRequest(requested = true, quietEndedExternally = false))
        assertFalse(DndMode.keepSoundReplacementRequest(requested = false, quietEndedExternally = false))
    }

    @Test
    fun restoresSnapshotWhenTurningOffOrWhenExternalDndWasActive() {
        val filterAll = 1
        val filterPriority = 2
        assertTrue(DndMode.shouldRestoreSnapshotAfterQuiet(DndTarget.OFF, filterAll, filterAll))
        assertTrue(DndMode.shouldRestoreSnapshotAfterQuiet(DndTarget.SOUND_REPLACE, filterPriority, filterAll))
        assertFalse(DndMode.shouldRestoreSnapshotAfterQuiet(DndTarget.SOUND_REPLACE, filterAll, filterAll))
    }
}
