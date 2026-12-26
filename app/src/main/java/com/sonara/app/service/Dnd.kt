package com.sonara.app.service

import android.app.NotificationManager
import android.app.NotificationManager.Policy
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.sonara.app.data.Prefs
import com.sonara.app.logic.DndMode
import com.sonara.app.logic.DndTarget

object Dnd {
    private const val PREF_SESSION = "sound-session"
    private const val KEY_BEFORE = "before"
    private const val KEY_BEFORE_FILTER = "beforeFilter"
    private const val KEY_APPLIED = "applied"
    private const val KEY_APPLIED_MODE = "appliedMode"
    private const val KEY_REQUESTED = "requested"
    private const val KEY_DIRECT = "mutesDirectly"
    private const val EXTERNAL_CHANGE_GRACE_MS = 1_500L

    @Volatile private var lastQuietApplyMs = 0L
    private val recheckHandler = Handler(Looper.getMainLooper())

    private fun manager(context: Context) = context.getSystemService(NotificationManager::class.java)
    private fun state(context: Context) = context.getSharedPreferences(PREF_SESSION, 0)

    fun hasAccess(context: Context) = manager(context).isNotificationPolicyAccessGranted
    /** Policy access is only needed on phones that refused to mute original sounds directly. */
    fun needsAccess(context: Context) = !state(context).getBoolean(KEY_DIRECT, true)
    fun isActive(context: Context) =
        manager(context).currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL

    private val categories = Policy.PRIORITY_CATEGORY_ALARMS or Policy.PRIORITY_CATEGORY_MEDIA or
        Policy.PRIORITY_CATEGORY_SYSTEM or Policy.PRIORITY_CATEGORY_CALLS or Policy.PRIORITY_CATEGORY_REPEAT_CALLERS

    private val fullSuppressedEffects = Policy.SUPPRESSED_EFFECT_FULL_SCREEN_INTENT or
        Policy.SUPPRESSED_EFFECT_LIGHTS or Policy.SUPPRESSED_EFFECT_PEEK or
        Policy.SUPPRESSED_EFFECT_STATUS_BAR or Policy.SUPPRESSED_EFFECT_BADGE or
        Policy.SUPPRESSED_EFFECT_AMBIENT or Policy.SUPPRESSED_EFFECT_NOTIFICATION_LIST

    private fun policy(categories: Int, calls: Int, messages: Int, effects: Int, conversations: Int) =
        if (Build.VERSION.SDK_INT >= 30) Policy(categories, calls, messages, effects, conversations)
        else Policy(categories, calls, messages, effects)

    private fun Policy.conversations() = if (Build.VERSION.SDK_INT >= 30) priorityConversationSenders else 0

    private fun Policy.snapshot() = listOf(priorityCategories, priorityCallSenders, priorityMessageSenders,
        suppressedVisualEffects, conversations()).joinToString(",")

    private fun original(context: Context): Policy? {
        val values = state(context).getString(KEY_BEFORE, null)?.split(",")?.mapNotNull { it.toIntOrNull() }
        if (values?.size != 5) return null
        return policy(values[0], values[1], values[2], values[3], values[4])
    }

    private fun originalFilter(context: Context): Int =
        state(context).getInt(KEY_BEFORE_FILTER, NotificationManager.INTERRUPTION_FILTER_ALL)

    private fun appliedMode(context: Context): DndTarget? {
        val raw = state(context).getString(KEY_APPLIED_MODE, null)
            ?: return if (state(context).contains(KEY_APPLIED)) DndTarget.SOUND_REPLACE else null
        return runCatching { DndTarget.valueOf(raw) }.getOrNull()
    }

    private fun matchesApplied(context: Context, expectedMode: DndTarget): Boolean = try {
        val nm = manager(context)
        hasAccess(context) &&
            nm.currentInterruptionFilter == NotificationManager.INTERRUPTION_FILTER_PRIORITY &&
            appliedMode(context) == expectedMode &&
            state(context).getString(KEY_APPLIED, null) == nm.notificationPolicy.snapshot()
    } catch (_: SecurityException) { false }

    /** Sonara holds Do Not Disturb itself because the phone ignored the request to mute other apps. */
    private fun holdsSound(context: Context): Boolean = matchesApplied(context, DndTarget.SOUND_REPLACE)

    /** Original sounds are muted and Sonara may play its own. An external Do Not Disturb mode keeps it silent. */
    fun controlsSound(context: Context): Boolean =
        (NotifierListener.silencing.value && !isActive(context)) || holdsSound(context)

    /** Do Not Disturb set by Sonara can also silence the system ringtone. */
    fun mayMuteCalls(context: Context): Boolean = holdsSound(context) || controlsQuiet(context)

    /** Do Not Disturb is on, and Sonara did not turn it on. */
    private fun isExternal(context: Context): Boolean =
        isActive(context) && !holdsSound(context) && !controlsQuiet(context)

    fun controlsQuiet(context: Context): Boolean = matchesApplied(context, DndTarget.FULL_QUIET)

    private fun clearSnapshot(context: Context) {
        state(context).edit()
            .remove(KEY_BEFORE)
            .remove(KEY_BEFORE_FILTER)
            .remove(KEY_APPLIED)
            .remove(KEY_APPLIED_MODE)
            .apply()
    }

    private fun restore(context: Context, before: Policy, beforeFilter: Int) {
        val nm = manager(context)
        val saved = state(context)
        if (nm.notificationPolicy.snapshot() == saved.getString(KEY_APPLIED, null)) {
            if (nm.currentInterruptionFilter == NotificationManager.INTERRUPTION_FILTER_PRIORITY) {
                nm.setInterruptionFilter(beforeFilter)
            }
            nm.notificationPolicy = before
        }
        clearSnapshot(context)
    }

    private fun buildPolicy(base: Policy, target: DndTarget): Policy {
        val effects = if (target == DndTarget.FULL_QUIET) fullSuppressedEffects else base.suppressedVisualEffects
        return policy(categories, Policy.PRIORITY_SENDERS_ANY, base.priorityMessageSenders,
            effects, base.conversations())
    }

    private fun applyPolicy(context: Context, nm: NotificationManager, base: Policy, beforeFilter: Int, target: DndTarget): Boolean {
        val saved = state(context)
        val next = buildPolicy(base, target)
        val committed = saved.edit()
            .putString(KEY_BEFORE, base.snapshot())
            .putInt(KEY_BEFORE_FILTER, beforeFilter)
            .putString(KEY_APPLIED, next.snapshot())
            .putString(KEY_APPLIED_MODE, target.name)
            .commit()
        if (!committed) return false
        nm.notificationPolicy = next
        val applied = nm.notificationPolicy
        saved.edit().putString(KEY_APPLIED, applied.snapshot()).apply()
        if (applied.priorityCategories != categories) {
            restore(context, base, beforeFilter)
            return false
        }
        if (target == DndTarget.FULL_QUIET) {
            lastQuietApplyMs = SystemClock.elapsedRealtime()
        }
        nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
        if (target == DndTarget.FULL_QUIET) scheduleQuietRecheck(context)
        return true
    }

    /** Catch an external DND change that arrived during the grace window and was ignored. */
    private fun scheduleQuietRecheck(context: Context) {
        val app = context.applicationContext
        recheckHandler.removeCallbacksAndMessages(null)
        recheckHandler.postDelayed({
            try {
                syncExternalState(app)
            } catch (_: SecurityException) {
                // Access was revoked; the next apply handles the saved session.
            }
        }, EXTERNAL_CHANGE_GRACE_MS)
    }

    private fun clearQuietIfExternalChanged(
        context: Context,
        nm: NotificationManager,
        saved: android.content.SharedPreferences,
        existingBefore: Policy?,
    ): Boolean {
        val prefs = Prefs.get(context)
        if (!prefs.quietMode) return false
        val withinGrace = SystemClock.elapsedRealtime() - lastQuietApplyMs < EXTERNAL_CHANGE_GRACE_MS
        val cleared = DndMode.shouldClearQuietOnExternalChange(
            appliedMode = appliedMode(context),
            currentFilter = nm.currentInterruptionFilter,
            expectedFilter = NotificationManager.INTERRUPTION_FILTER_PRIORITY,
            withinGraceWindow = withinGrace,
        )
        if (!cleared) return false
        existingBefore?.let { before ->
            if (nm.notificationPolicy.snapshot() == saved.getString(KEY_APPLIED, null)) {
                runCatching { nm.notificationPolicy = before }
            }
        }
        // Respect the external change: do not turn DND back on for sound replacement.
        val requested = DndMode.keepSoundReplacementRequest(
            requested = saved.getBoolean(KEY_REQUESTED, false),
            quietEndedExternally = true,
        )
        saved.edit().putBoolean(KEY_REQUESTED, requested).apply()
        clearSnapshot(context)
        prefs.quietMode = false
        NotifierListener.instance?.updateStatusNote()
        NotifierListener.requestSweep()
        return true
    }

    /**
     * Sync full quiet mode when Android's interruption filter changes outside Sonara.
     * Returns true if quiet mode was turned off due to an external change.
     */
    @Synchronized
    fun syncExternalState(context: Context): Boolean {
        if (!hasAccess(context)) return false
        val cleared = clearQuietIfExternalChanged(context, manager(context), state(context), original(context))
        if (cleared) apply(context)
        return cleared
    }

    // Remember consent separately from portable preferences.
    // Sound replacement never takes over an external DND mode; explicit full quiet mode saves and restores it.
    @Synchronized
    fun apply(context: Context, start: Boolean = false) {
        val prefs = Prefs.get(context)
        val enabled = prefs.enabled
        val quiet = prefs.quietMode
        val saved = state(context)
        if (start || !enabled) saved.edit().putBoolean(KEY_REQUESTED, enabled).apply()
        val connected = NotifierListener.instance != null
        // Android itself applies the exceptions of a mode set outside Sonara, so give it the sounds back.
        // NotifierListener calls this again when the mode ends.
        if (connected && enabled && !quiet && !needsAccess(context) && isExternal(context)) {
            NotifierListener.instance?.silenceOriginals(false)
            return
        }
        // Preferred method: no Do Not Disturb icon and no policy access needed.
        val silenced = NotifierListener.instance?.silenceOriginals(enabled || quiet) == true
        if (connected && (enabled || quiet) && needsAccess(context) == silenced)
            saved.edit().putBoolean(KEY_DIRECT, silenced).apply()
        if (!hasAccess(context)) return

        val nm = manager(context)
        val existingBefore = original(context)
        val existingBeforeFilter = originalFilter(context)
        val currentMode = appliedMode(context)

        try {
            if (!start && clearQuietIfExternalChanged(context, nm, saved, existingBefore)) {
                return apply(context)
            }
            if (silenced) {
                // Also ends a session left by a version that always used Do Not Disturb.
                existingBefore?.let { restore(context, it, existingBeforeFilter) }
                return
            }
            val target = DndMode.resolveTarget(enabled, connected, prefs.quietMode)

            when (target) {
                DndTarget.FULL_QUIET -> {
                    if (controlsQuiet(context)) return
                    val base = existingBefore ?: nm.notificationPolicy
                    val baseFilter = if (existingBefore != null) existingBeforeFilter else nm.currentInterruptionFilter
                    applyPolicy(context, nm, base, baseFilter, DndTarget.FULL_QUIET)
                }

                DndTarget.SOUND_REPLACE -> {
                    if (existingBefore != null) {
                        if (currentMode == DndTarget.FULL_QUIET) {
                            if (DndMode.shouldRestoreSnapshotAfterQuiet(
                                    target, existingBeforeFilter, NotificationManager.INTERRUPTION_FILTER_ALL
                                )
                            ) {
                                restore(context, existingBefore, existingBeforeFilter)
                                return
                            }
                            if (saved.getBoolean(KEY_REQUESTED, false)) {
                                applyPolicy(context, nm, existingBefore, existingBeforeFilter, DndTarget.SOUND_REPLACE)
                                return
                            }
                            restore(context, existingBefore, existingBeforeFilter)
                            return
                        }
                        if (holdsSound(context)) return
                        if (!start) saved.edit().remove(KEY_REQUESTED).apply()
                        restore(context, existingBefore, existingBeforeFilter)
                    }
                    if (!saved.getBoolean(KEY_REQUESTED, false)) return
                    if (isActive(context)) {
                        saved.edit().remove(KEY_REQUESTED).apply()
                        return
                    }
                    applyPolicy(
                        context,
                        nm,
                        nm.notificationPolicy,
                        NotificationManager.INTERRUPTION_FILTER_ALL,
                        DndTarget.SOUND_REPLACE,
                    )
                }

                DndTarget.OFF -> {
                    existingBefore?.let { before ->
                        if (!holdsSound(context) && !controlsQuiet(context) && !start) {
                            saved.edit().remove(KEY_REQUESTED).apply()
                        }
                        restore(context, before, existingBeforeFilter)
                    }
                }
            }
        } catch (_: SecurityException) {
            // Keep the snapshot if Android revokes access during a transition.
        }
    }
}
