package com.sonara.legacy.logic

data class NotificationAudio(val mirror: Boolean, val play: Boolean, val vibrate: Boolean) {
    companion object {
        fun resolve(quick: String, mode: String, mirrorMode: Boolean, fresh: Boolean): NotificationAudio {
            val normal = quick == Modes.NORMAL
            val mirror = normal && mirrorMode
            return NotificationAudio(
                mirror,
                play = fresh && normal && mode != "VIBRATE",
                vibrate = fresh && (quick == Modes.VIBRATE || normal && mode != "SOUND"),
            )
        }

        fun sources(custom: String, global: String) =
            listOf(custom, global).filter { it.isNotBlank() }.distinct()
    }
}
