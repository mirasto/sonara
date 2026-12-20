package com.sonara.legacy.service

import android.app.NotificationManager
import android.app.NotificationManager.Policy
import android.content.Context
import com.sonara.legacy.data.Prefs

/**
 * Allow calls, alarms and media in priority mode while
 * other notification sounds are muted.
 * Sonara plays the alerts directly via Sounder.
 */
object Dnd {
    fun hasAccess(context: Context): Boolean =
        (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
            .isNotificationPolicyAccessGranted

    fun apply(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (!nm.isNotificationPolicyAccessGranted) return
        val prefs = Prefs.get(context)
        if (prefs.enabled && prefs.dndMode) {
            nm.notificationPolicy = Policy(
                Policy.PRIORITY_CATEGORY_ALARMS
                        or Policy.PRIORITY_CATEGORY_MEDIA
                        or Policy.PRIORITY_CATEGORY_SYSTEM
                        or Policy.PRIORITY_CATEGORY_CALLS
                        or Policy.PRIORITY_CATEGORY_REPEAT_CALLERS,
                Policy.PRIORITY_SENDERS_ANY,
                Policy.PRIORITY_SENDERS_ANY,
                0, // Keep the notification visible
            )
            nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
        } else {
            nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
        }
    }

    fun isActive(context: Context): Boolean {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        return nm.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL
    }
}
