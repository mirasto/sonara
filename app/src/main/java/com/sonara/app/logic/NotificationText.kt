package com.sonara.app.logic

import android.app.Notification
import android.os.Bundle

/**
 * Reads the fields of a notification from another app. That app controls the data, so a field can be damaged,
 * have an unexpected type or be very long. None of this may stop the listener.
 */
internal object NotificationText {
    /** Longer than any real message. Android cannot read back a database row of a few megabytes. */
    const val MAX_LENGTH = 10_000

    private inline fun <T> read(default: T, block: () -> T): T = try {
        block()
    } catch (_: RuntimeException) {
        default
    }

    private fun field(extras: Bundle, key: String): String = read("") {
        val value = extras.getCharSequence(key) ?: return@read ""
        if (value.length <= MAX_LENGTH) return@read value.toString()
        // Do not cut an emoji in half.
        val end = if (value[MAX_LENGTH - 1].isHighSurrogate()) MAX_LENGTH - 1 else MAX_LENGTH
        value.subSequence(0, end).toString()
    }

    fun title(extras: Bundle): String = field(extras, Notification.EXTRA_TITLE)

    fun text(extras: Bundle): String =
        field(extras, Notification.EXTRA_BIG_TEXT).ifBlank { field(extras, Notification.EXTRA_TEXT) }

    /** The time of the last chat message tells a repeated "ok" from an update of the same message. */
    @Suppress("DEPRECATION")
    fun messageTime(extras: Bundle): Long = read(0L) {
        (extras.getParcelableArray(Notification.EXTRA_MESSAGES)?.lastOrNull() as? Bundle)?.getLong("time") ?: 0L
    }

    fun hasMediaSession(extras: Bundle): Boolean = read(false) { extras.containsKey(Notification.EXTRA_MEDIA_SESSION) }
}
