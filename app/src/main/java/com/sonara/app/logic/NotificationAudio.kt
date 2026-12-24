package com.sonara.app.logic

data class NotificationAudio(val play: Boolean, val vibrate: Boolean) {
    companion object {
        fun resolve(mode: String, fresh: Boolean) = NotificationAudio(
            play = fresh && (mode == Modes.NORMAL || mode == Modes.BOTH),
            vibrate = fresh && (mode == Modes.VIBRATE || mode == Modes.BOTH),
        )

        fun sources(custom: String, global: String) =
            listOf(custom, global).filter { it.isNotBlank() }.distinct()

        /** Player gain that brings a stream at [actualDb] down to [wantedDb]. A player cannot amplify. */
        fun matchGain(wantedDb: Float, actualDb: Float): Float = when {
            wantedDb.isNaN() || actualDb.isNaN() -> 1f
            wantedDb == Float.NEGATIVE_INFINITY -> 0f
            wantedDb >= actualDb -> 1f
            else -> Math.pow(10.0, (wantedDb - actualDb) / 20.0).toFloat()
        }
    }
}
