package com.sonara.legacy.logic

data class NotificationAudio(val mirror: Boolean, val channelSound: Boolean, val play: Boolean, val vibrate: Boolean) {
    companion object {
        fun resolve(quick: String, mode: String, mirrorMode: Boolean, fresh: Boolean, custom: Boolean): NotificationAudio {
            val normal = quick == Modes.NORMAL
            val mirror = normal && mirrorMode
            val channel = mirror && fresh && !custom
            val direct = fresh && !channel
            return NotificationAudio(
                mirror, channel,
                play = direct && normal && mode != "VIBRATE",
                vibrate = direct && (quick == Modes.VIBRATE || normal && mode != "SOUND"),
            )
        }

        fun sources(custom: String, global: String) =
            listOf(custom, global).filter { it.isNotBlank() }.distinct()
    }
}
