package com.sonara.legacy.logic

data class NotificationAudio(val play: Boolean, val vibrate: Boolean) {
    companion object {
        fun resolve(mode: String, fresh: Boolean) = NotificationAudio(
            play = fresh && (mode == Modes.NORMAL || mode == Modes.BOTH),
            vibrate = fresh && (mode == Modes.VIBRATE || mode == Modes.BOTH),
        )

        fun sources(custom: String, global: String) =
            listOf(custom, global).filter { it.isNotBlank() }.distinct()
    }
}
