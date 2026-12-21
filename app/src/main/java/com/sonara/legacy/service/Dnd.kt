package com.sonara.legacy.service

import android.app.NotificationManager
import android.app.NotificationManager.Policy
import android.content.Context
import android.os.Build
import com.sonara.legacy.data.Prefs

object Dnd {
    private fun manager(context: Context) = context.getSystemService(NotificationManager::class.java)
    private fun state(context: Context) = context.getSharedPreferences("sound-session", 0)

    fun hasAccess(context: Context) = manager(context).isNotificationPolicyAccessGranted
    fun isActive(context: Context) =
        manager(context).currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL

    private val categories = Policy.PRIORITY_CATEGORY_ALARMS or Policy.PRIORITY_CATEGORY_MEDIA or
        Policy.PRIORITY_CATEGORY_SYSTEM or Policy.PRIORITY_CATEGORY_CALLS or Policy.PRIORITY_CATEGORY_REPEAT_CALLERS

    private fun policy(categories: Int, calls: Int, messages: Int, effects: Int, conversations: Int) =
        if (Build.VERSION.SDK_INT >= 30) Policy(categories, calls, messages, effects, conversations)
        else Policy(categories, calls, messages, effects)

    private fun Policy.conversations() = if (Build.VERSION.SDK_INT >= 30) priorityConversationSenders else 0

    private fun Policy.snapshot() = listOf(priorityCategories, priorityCallSenders, priorityMessageSenders,
        suppressedVisualEffects, conversations()).joinToString(",")

    private fun original(context: Context): Policy? {
        val values = state(context).getString("before", null)?.split(",")?.mapNotNull { it.toIntOrNull() }
        if (values?.size != 5) return null
        return policy(values[0], values[1], values[2], values[3], values[4])
    }

    fun controlsSound(context: Context): Boolean = try {
        val nm = manager(context)
        hasAccess(context) && nm.currentInterruptionFilter == NotificationManager.INTERRUPTION_FILTER_PRIORITY &&
            state(context).getString("applied", null) == nm.notificationPolicy.snapshot()
    } catch (_: SecurityException) { false }

    private fun restore(context: Context, before: Policy) {
        val nm = manager(context)
        val saved = state(context)
        if (nm.notificationPolicy.snapshot() == saved.getString("applied", null)) {
            if (controlsSound(context)) nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
            nm.notificationPolicy = before
        }
        saved.edit().remove("before").remove("applied").apply()
    }

    // Remember consent separately from portable preferences. Never take over another DND mode.
    @Synchronized
    fun apply(context: Context, start: Boolean = false) {
        val enabled = Prefs.get(context).enabled
        val saved = state(context)
        if (start || !enabled) saved.edit().putBoolean("requested", enabled).apply()
        if (!hasAccess(context)) return
        val nm = manager(context)
        val connected = NotifierListener.instance != null
        try {
            original(context)?.let { before ->
                val ours = controlsSound(context)
                if (enabled && connected && ours) return
                if (!ours && !start) saved.edit().remove("requested").apply()
                restore(context, before)
            }
            if (!enabled || !connected || !saved.getBoolean("requested", false)) return
            if (isActive(context)) {
                saved.edit().remove("requested").apply()
                return
            }
            val old = nm.notificationPolicy
            val next = policy(categories, Policy.PRIORITY_SENDERS_ANY, old.priorityMessageSenders,
                old.suppressedVisualEffects, old.conversations())
            if (!saved.edit().putString("before", old.snapshot()).putString("applied", next.snapshot()).commit()) return
            nm.notificationPolicy = next
            val applied = nm.notificationPolicy
            saved.edit().putString("applied", applied.snapshot()).apply()
            if (applied.priorityCategories != categories) {
                restore(context, old)
                return
            }
            nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
        } catch (_: SecurityException) {
            // Keep the snapshot if Android revokes access during a transition.
        }
    }
}
