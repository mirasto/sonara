package com.sonara.app

import com.sonara.app.logic.LoudnessMeter
import com.sonara.app.logic.NotificationAudio
import com.sonara.app.logic.SoundLoudness
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import org.junit.Assert.*
import org.junit.Test

class SoundLoudnessTest {
    private fun measure(seconds: Double, rate: Int = 48_000, channels: Int = 2, wave: (Double) -> Double): Float? {
        val meter = LoudnessMeter(rate, channels)
        for (i in 0 until (seconds * rate).toInt()) repeat(channels) { meter.add(wave(i.toDouble() / rate).toFloat()) }
        return meter.integrated()
    }

    private fun tone(amplitude: Double, hz: Double = 997.0) = { t: Double -> amplitude * sin(2 * PI * hz * t) }
    private fun db(gain: Float) = 20 * log10(gain)

    /** BS.1770: a full-scale 997 Hz sine in both channels reads 0 LUFS. */
    @Test fun matchesTheStandard() {
        for (rate in listOf(8_000, 22_050, 44_100, 48_000, 96_000)) {
            assertEquals("$rate Hz", 0f, measure(2.0, rate, wave = tone(1.0))!!, .15f)
            assertEquals("$rate Hz", -20f, measure(2.0, rate, wave = tone(.1))!!, .15f)
        }
    }

    /** The same signal written by ffmpeg reads -21.2 LUFS in its ebur128 filter. */
    @Test fun matchesFfmpegOnADecayingChime() {
        val chime = { t: Double -> .25 * exp(-4 * t) * (sin(2 * PI * 880 * t) + .5 * sin(2 * PI * 1760 * t)) }
        assertEquals(-21.2f, measure(1.5, wave = chime)!!, .2f)
    }

    @Test fun monoPlaysOnBothChannels() =
        assertEquals(measure(1.0, channels = 2, wave = tone(.3))!!, measure(1.0, channels = 1, wave = tone(.3))!!, .01f)

    @Test fun pausesDoNotHideALoudSound() {
        val loud = tone(.8)
        val whole = measure(2.0, wave = loud)!!
        assertEquals(whole, measure(10.0) { if (it < 2) loud(it) else 0.0 }!!, .8f)
    }

    @Test fun silenceAndNoAudio() {
        assertEquals(SoundLoudness.SILENCE, measure(2.0) { 0.0 }!!, 0f)
        assertEquals(SoundLoudness.SILENCE, measure(.01) { 0.0 }!!, 0f)
        assertNull(LoudnessMeter(48_000, 2).integrated())
        assertEquals(1f, SoundLoudness.gain(SoundLoudness.SILENCE, -20f), 0f)
    }

    /** A click shorter than one block counts with its real energy, so it sounds quieter. */
    @Test fun veryShortSounds() {
        assertEquals(-6f, measure(.1, wave = tone(1.0))!!, .3f)
        assertEquals(-9f, measure(.05, wave = tone(1.0))!!, .3f)
        assertTrue(measure(.0001, wave = tone(1.0))!!.isFinite())
    }

    @Test fun clippedAndDamagedSamples() {
        val clean = measure(1.0, wave = tone(1.0))!!
        val clipped = measure(1.0) { (4 * tone(1.0)(it)).coerceIn(-1.0, 1.0) }!!
        assertTrue("$clipped", clipped > clean + 1.5f && clipped < clean + 4f)
        val meter = LoudnessMeter(48_000, 1)
        meter.add(Float.NaN)
        meter.add(Float.POSITIVE_INFINITY)
        repeat(48_000) { meter.add(tone(.1)(it / 48_000.0).toFloat()) }
        assertEquals(-20f, meter.integrated()!!, .2f)
    }

    @Test fun loudFilesReachTheReferenceAndQuietOnesStay() {
        assertEquals(-16f, db(SoundLoudness.gain(-4f, -20f)), .01f)
        assertEquals(-8f, db(SoundLoudness.gain(-10f, -18f)), .01f)
        assertEquals(1f, SoundLoudness.gain(-20f, -20f), 0f)
        assertEquals(1f, SoundLoudness.gain(-35f, -20f), 0f)
    }

    @Test fun oddReferencesAreLimited() {
        for (bad in listOf(null, Float.NaN, Float.NEGATIVE_INFINITY, SoundLoudness.SILENCE))
            assertEquals(SoundLoudness.gain(-6f, SoundLoudness.DEFAULT_REFERENCE), SoundLoudness.gain(-6f, bad), 0f)
        assertEquals(-22f, db(SoundLoudness.gain(-6f, -40f)), .01f)
        assertEquals(-8f, db(SoundLoudness.gain(-6f, 0f)), .01f)
        assertEquals(-24f, db(SoundLoudness.gain(6f, -28f)), .01f)
    }

    @Test fun unknownLoudnessIsLoweredModerately() {
        assertEquals(-8f, db(SoundLoudness.gain(null, -20f)), .01f)
        assertEquals(SoundLoudness.gain(null, -20f), SoundLoudness.gain(Float.NaN, null), 0f)
    }

    /** At every pair of volumes a loud file ends as loud as the system sound it is compared with. */
    @Test fun loudFileMatchesTheSystemSoundWithAndWithoutBoost() {
        val cut = SoundLoudness.gain(-4f, -20f)
        fun played(stream: Float, file: Float): Double {
            val gain = NotificationAudio.fileGain(stream, file)
            return gain.coerceAtMost(1f) * 10.0.pow(NotificationAudio.boostMb(gain) / 2000.0)
        }
        for (stream in listOf(.01f, .5f, 1f, 2f, 5f, 20f, 150f))
            assertEquals("stream $stream", -16.0, 20 * log10(played(stream, cut) / played(stream, 1f)), .05)
        // A loud file needs no boost, so it cannot be driven into distortion.
        assertEquals(0, NotificationAudio.boostMb(NotificationAudio.fileGain(5f, cut)))
        assertEquals(0f, NotificationAudio.fileGain(0f, cut), 0f)
    }

    @Test fun onlyPhoneSoundsAreBuiltIn() {
        assertTrue(SoundLoudness.isBuiltIn("content", "media", "/internal/audio/media/12"))
        assertTrue(SoundLoudness.isBuiltIn("content", "0@media", "/internal/audio/media/12"))
        assertTrue(SoundLoudness.isBuiltIn("file", "", "/system/media/audio/notifications/a.ogg"))
        assertFalse(SoundLoudness.isBuiltIn("content", "media", "/external/audio/media/12"))
        assertFalse(SoundLoudness.isBuiltIn("file", "", "/data/user/0/com.sonara.app/files/app-sounds/x/a.mp3"))
        assertFalse(SoundLoudness.isBuiltIn("content", "other", "/internal/audio/media/12"))
        assertFalse(SoundLoudness.isBuiltIn(null, null, null))
    }
}
