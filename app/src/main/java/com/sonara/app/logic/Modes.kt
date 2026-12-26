package com.sonara.app.logic

import com.sonara.app.choose
import com.sonara.app.data.Prefs
import java.util.Calendar

/** Quick alert modes and the night schedule. */
object Modes {
    const val NORMAL = "NORMAL"   // Use configured settings
    const val BOTH = "BOTH"
    val choices get() = listOf(NORMAL, BOTH, VIBRATE, SILENT)
    const val VIBRATE = "VIBRATE" // Vibration only
    const val SILENT = "SILENT"   // Silent

    fun label(mode: String): String = when (mode) {
        BOTH -> choose("Звук і вібрація", "Sound and vibration")
        VIBRATE -> choose("Вібрація", "Vibrate")
        SILENT -> choose("Тиша", "Silent")
        else -> choose("Звук", "Sound")
    }

    // Schedule calculations

    /** Check whether a time falls in a night interval that can cross midnight. */
    fun isNight(enabled: Boolean, startMinutes: Int, endMinutes: Int, nowMinutes: Int): Boolean {
        if (!enabled || startMinutes == endMinutes) return false
        return if (startMinutes < endMinutes) nowMinutes >= startMinutes && nowMinutes < endMinutes
        else nowMinutes >= startMinutes || nowMinutes < endMinutes
    }

    /** A manual selection overrides the scheduled night mode. */
    fun effectiveOf(night: Boolean, manualOverride: Boolean, nightMode: String, quickMode: String): String =
        if (night && !manualOverride) nightMode else quickMode

    /** Next end of the night interval in milliseconds. */
    fun nightEndAt(endMinutes: Int, now: Long): Long {
        val cal = Calendar.getInstance().apply {
            timeInMillis = now
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val nowMinutes = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        cal.set(Calendar.HOUR_OF_DAY, endMinutes / 60)
        cal.set(Calendar.MINUTE, endMinutes % 60)
        if (endMinutes <= nowMinutes) cal.add(Calendar.DAY_OF_YEAR, 1)
        return cal.timeInMillis
    }

    fun minutesOfDay(now: Long = System.currentTimeMillis()): Int {
        val cal = Calendar.getInstance().apply { timeInMillis = now }
        return cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
    }

    fun formatTime(minutes: Int): String = "%02d:%02d".format(minutes / 60, minutes % 60)

    // Settings helpers

    fun isNightNow(prefs: Prefs): Boolean =
        isNight(prefs.nightEnabled, prefs.nightStart, prefs.nightEnd, minutesOfDay())

    /** No timer is longer than a night with an extra hour. A later end means that the clock was set back. */
    private const val MAX_TIMER_MS = 25 * 60 * 60 * 1000L

    /** The end of a timer, or 0 if it cannot be right for the current clock. */
    fun validUntil(until: Long, now: Long = System.currentTimeMillis()): Long =
        if (until - now > MAX_TIMER_MS) 0L else until

    /** Check whether the manual night override still applies. */
    fun overrideActive(prefs: Prefs): Boolean =
        prefs.nightOverrideUntil > System.currentTimeMillis()

    /** The mode chosen by hand for this night, or null if the day mode or the schedule applies. */
    private fun nightChoice(prefs: Prefs): String? =
        prefs.nightOverrideMode.takeIf { it in choices && overrideActive(prefs) && isNightNow(prefs) }

    fun effective(prefs: Prefs): String =
        nightChoice(prefs)?.let { if (it == BOTH) NORMAL else it }
            ?: effectiveOf(isNightNow(prefs), overrideActive(prefs), prefs.nightMode, prefs.quickMode)

    /**
     * A manual mode selected at night remains in effect
     * until the current night interval ends.
     */
    fun notificationMode(prefs: Prefs): String {
        nightChoice(prefs)?.let { return it }
        val mode = effective(prefs)
        if (mode != NORMAL) return mode
        return when (prefs.notifAlertMode) {
            "VIBRATE" -> VIBRATE
            "BOTH" -> BOTH
            else -> NORMAL
        }
    }

    fun applyManual(prefs: Prefs, mode: String) {
        require(mode in choices)
        if (isNightNow(prefs)) {
            // Keep the daytime mode, so it returns by itself when the night ends.
            prefs.nightOverrideMode = mode
            prefs.nightOverrideUntil = nightEndAt(prefs.nightEnd, System.currentTimeMillis())
            return
        }
        // Preserve the two stored keys for existing installs and JSON backups.
        if (mode == NORMAL || mode == BOTH) prefs.notifAlertMode = if (mode == NORMAL) "SOUND" else "BOTH"
        prefs.quickMode = if (mode == BOTH) NORMAL else mode
        clearOverride(prefs)
    }

    /** Clear the override when the schedule changes. */
    fun clearOverride(prefs: Prefs) {
        prefs.nightOverrideUntil = 0L
        prefs.nightOverrideMode = ""
    }
}
