package com.sonara.app.logic

/** What actually happened to the alert of an allowed notification. Stored codes, do not rename. */
object AlertOutcome {
    const val SOUND = "SOUND"
    const val VIBRATION = "VIBRATION"
    const val NIGHT_VIBRATION = "NIGHT_VIBRATION"
    const val NIGHT = "NIGHT"
    const val SILENT_MODE = "SILENT_MODE"
    const val QUIET = "QUIET"
    const val APP_MUTED = "APP_MUTED"
    const val REPEAT = "REPEAT"
    const val CALL = "CALL"
    const val VOLUME = "VOLUME"
    const val FAILED = "FAILED"
    const val PHONE_DND = "PHONE_DND"
    const val PHONE = "PHONE"

    /** [night] means that the night schedule, not a manual choice, selected the mode. */
    fun of(audio: NotificationAudio, night: Boolean, audible: Boolean, played: Boolean): String = when {
        audio.play && audible && played -> SOUND
        audio.vibrate -> if (night) NIGHT_VIBRATION else VIBRATION
        !audio.play -> if (night) NIGHT else SILENT_MODE
        !audible -> VOLUME
        else -> FAILED
    }
}
