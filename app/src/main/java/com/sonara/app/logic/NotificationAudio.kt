package com.sonara.app.logic

data class NotificationAudio(val play: Boolean, val vibrate: Boolean) {
    companion object {
        fun resolve(mode: String, fresh: Boolean) = NotificationAudio(
            play = fresh && (mode == Modes.NORMAL || mode == Modes.BOTH),
            vibrate = fresh && (mode == Modes.VIBRATE || mode == Modes.BOTH),
        )

        fun sources(custom: String, global: String) =
            listOf(custom, global).filter { it.isNotBlank() }.distinct()

        /**
         * Convert a value of AudioManager.getStreamVolumeDb to an amplitude from 0 to 1.
         * Android returns decibels, zero at most. Samsung returns the amplitude itself, 1 at full volume.
         * [full] is the value of the same stream at its maximum volume.
         */
        fun amplitude(value: Float, full: Float): Float = when {
            value.isNaN() || full.isNaN() -> Float.NaN
            full > 0f -> value.coerceIn(0f, 1f)
            else -> Math.pow(10.0, value / 20.0).toFloat().coerceIn(0f, 1f)
        }

        /** Gain that brings a stream with amplitude [actual] to [wanted]. Above 1 it needs a boost. */
        fun matchGain(wanted: Float, actual: Float): Float = when {
            wanted.isNaN() || actual.isNaN() || actual <= 0f -> 1f
            else -> wanted / actual
        }

        /**
         * Gain of one file on a stream that needs [stream], for a file lowered to [file] (0 to 1).
         * The stream gain is limited first: otherwise the part a boost cannot reach would
         * swallow the cut, and a loud file would sound louder than a system sound again.
         */
        fun fileGain(stream: Float, file: Float): Float =
            stream.coerceAtMost(Math.pow(10.0, MAX_BOOST_MB / 2000.0).toFloat()) * file

        /** Boost in millibels for the part of [gain] a player cannot reach by itself. */
        fun boostMb(gain: Float): Int =
            if (gain <= 1f) 0 else (2000 * Math.log10(gain.toDouble())).toInt().coerceAtMost(MAX_BOOST_MB)

        /** A stronger boost would distort the sound. */
        const val MAX_BOOST_MB = 1500
    }
}
