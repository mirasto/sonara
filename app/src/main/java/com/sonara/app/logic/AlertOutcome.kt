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

    const val CHANNEL = "CHANNEL"
    const val CHANNEL_VIBRATION = "CHANNEL_VIBRATION"
    const val PHONE_VIBRATION = "PHONE_VIBRATION"
    const val PHONE_SILENT = "PHONE_SILENT"
}

/** What Android itself would do for the notification channel of an app. */
enum class ChannelAlert {
    SOUND, VIBRATION, NONE;

    companion object {
        /** NotificationManager.IMPORTANCE_DEFAULT, the lowest importance that alerts. */
        private const val ALERTING = 3

        fun of(importance: Int, hasSound: Boolean, vibrates: Boolean) = when {
            importance < ALERTING -> NONE
            hasSound -> SOUND
            vibrates -> VIBRATION
            else -> NONE
        }
    }
}

/** Notifications that Android keeps out of sight: background work, updates and similar service notes. */
object BackgroundNotice {
    /** NotificationManager.IMPORTANCE_MIN and IMPORTANCE_LOW. */
    private const val MIN = 1
    private const val LOW = 2

    /**
     * A minimized channel is always background. A silent one is background only while it reports
     * ongoing work, because chats and other useful messages can be silent too.
     */
    fun matches(importance: Int, ongoing: Boolean, progress: Boolean) =
        importance <= MIN || (importance == LOW && (ongoing || progress))
}

/** Group rules with which an app tells Android not to alert for one notification. */
object GroupAlert {
    /** Notification.GROUP_ALERT_SUMMARY and GROUP_ALERT_CHILDREN. */
    private const val SUMMARY = 1
    private const val CHILDREN = 2
    /** The group that androidx NotificationCompat.setSilent uses. */
    private const val SILENT_GROUP = "silent"

    /** The summary only repeats what its children have already announced. */
    fun mutedSummary(group: String?, isSummary: Boolean, behavior: Int) =
        group != null && isSummary && behavior == CHILDREN

    /**
     * The app asked for a silent notification. Children of other groups are not included:
     * Sonara skips empty summaries, so muting such children could lose the only alert.
     */
    fun silent(group: String?, isSummary: Boolean, behavior: Int) =
        group == SILENT_GROUP && !isSummary && behavior == SUMMARY
}

enum class PhoneRinger { NORMAL, VIBRATE, SILENT }

/** The alert to make and the [AlertOutcome] code to store if it succeeds. */
data class AlertPlan(val play: Boolean, val vibrate: Boolean, val outcome: String) {
    val silent get() = !play && !vibrate

    /** The code to store once it is known whether the sound could be heard. */
    fun result(audible: Boolean, played: Boolean): String = when {
        !play || (audible && played) -> outcome
        vibrate -> AlertOutcome.VIBRATION
        !audible -> AlertOutcome.VOLUME
        else -> AlertOutcome.FAILED
    }

    companion object {
        /**
         * Sonara modes decide whether to alert at all. The channel and the ringer mode can only
         * make the alert quieter, as in Android: a vibration replaces a sound that is not possible.
         * [night] means that the night schedule, not a manual choice, selected the mode.
         */
        fun of(mode: String, night: Boolean, channel: ChannelAlert, ringer: PhoneRinger): AlertPlan {
            val wanted = NotificationAudio.resolve(mode, fresh = true)
            fun silent(outcome: String) = AlertPlan(play = false, vibrate = false, outcome)
            fun vibration(outcome: String) = AlertPlan(play = false, vibrate = true, outcome)
            return when {
                !wanted.play && !wanted.vibrate -> silent(if (night) AlertOutcome.NIGHT else AlertOutcome.SILENT_MODE)
                channel == ChannelAlert.NONE -> silent(AlertOutcome.CHANNEL)
                ringer == PhoneRinger.SILENT -> silent(AlertOutcome.PHONE_SILENT)
                !wanted.play -> vibration(if (night) AlertOutcome.NIGHT_VIBRATION else AlertOutcome.VIBRATION)
                channel == ChannelAlert.VIBRATION -> vibration(AlertOutcome.CHANNEL_VIBRATION)
                ringer == PhoneRinger.VIBRATE -> vibration(AlertOutcome.PHONE_VIBRATION)
                else -> AlertPlan(play = true, vibrate = wanted.vibrate, AlertOutcome.SOUND)
            }
        }
    }
}
