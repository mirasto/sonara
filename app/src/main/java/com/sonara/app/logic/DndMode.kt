package com.sonara.app.logic

/** Desired Android Do Not Disturb mode managed by Sonara. */
enum class DndTarget {
    OFF,
    SOUND_REPLACE,
    FULL_QUIET,
}

/** Pure decision helpers for Do Not Disturb and full quiet mode transitions. */
object DndMode {
    /**
     * Resolve which DND session should be active.
     * Full quiet mode works independently of notification filtering and listener state.
     */
    fun resolveTarget(
        filteringEnabled: Boolean,
        listenerConnected: Boolean,
        quietModeEnabled: Boolean,
    ): DndTarget = when {
        quietModeEnabled -> DndTarget.FULL_QUIET
        filteringEnabled && listenerConnected -> DndTarget.SOUND_REPLACE
        else -> DndTarget.OFF
    }

    /**
     * Hide notifications only when Sonara relies on Android Do Not Disturb.
     * Otherwise Android mutes the sounds and notifications stay in the shade.
     */
    fun hidesNotifications(quietModeEnabled: Boolean, soundsMuted: Boolean): Boolean =
        quietModeEnabled && !soundsMuted

    /**
     * Decide whether a notification should be removed from the device while keeping
     * calls, alarms, and media controls intact.
     */
    fun shouldSuppressNotification(
        quietModeEnabled: Boolean,
        isProtected: Boolean,
        isAlarm: Boolean,
        isMediaPlayback: Boolean,
    ): Boolean = quietModeEnabled && !isProtected && !isAlarm && !isMediaPlayback

    /**
     * Detect when the user disables Do Not Disturb outside Sonara while full quiet mode is active.
     */
    fun shouldClearQuietOnExternalChange(
        appliedMode: DndTarget?,
        currentFilter: Int,
        expectedFilter: Int,
        withinGraceWindow: Boolean,
    ): Boolean = appliedMode == DndTarget.FULL_QUIET && !withinGraceWindow && currentFilter != expectedFilter

    /**
     * Keep a pending sound replacement request unless the user ended full quiet mode
     * outside Sonara. Otherwise Sonara would immediately turn Do Not Disturb back on.
     */
    fun keepSoundReplacementRequest(
        requested: Boolean,
        quietEndedExternally: Boolean,
    ): Boolean = requested && !quietEndedExternally

    /**
     * When leaving full quiet mode, restore the original snapshot instead of keeping
     * sound replacement if another DND mode was already active before Sonara took over.
     */
    fun shouldRestoreSnapshotAfterQuiet(
        target: DndTarget,
        beforeFilter: Int,
        filterAll: Int,
    ): Boolean = target == DndTarget.OFF || beforeFilter != filterAll
}
