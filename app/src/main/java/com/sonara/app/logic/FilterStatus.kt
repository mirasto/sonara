package com.sonara.app.logic

/** What the notification filtering card should explain to the user. */
enum class FilterStatus {
    OFF,
    DISCONNECTED,
    DO_NOT_DISTURB,
    /** Another app or the user holds a DND mode that Sonara must not replace. */
    OTHER_DND,
    /** Filtering works, but original app sounds play instead of Sonara's. */
    PAUSED,
    NIGHT,
    ACTIVE;

    companion object {
        /** A pause takes priority over night mode because original sounds still play at night. */
        fun resolve(
            enabled: Boolean,
            connected: Boolean,
            quietMode: Boolean,
            controlsSound: Boolean,
            systemDndActive: Boolean,
            night: Boolean,
        ): FilterStatus = when {
            !enabled -> OFF
            !connected -> DISCONNECTED
            quietMode -> DO_NOT_DISTURB
            !controlsSound && systemDndActive -> OTHER_DND
            !controlsSound -> PAUSED
            night -> NIGHT
            else -> ACTIVE
        }
    }
}
