package com.sonara.app

import android.media.AudioManager
import android.media.audiofx.AudioEffect
import android.media.audiofx.LoudnessEnhancer
import androidx.test.platform.app.InstrumentationRegistry
import com.sonara.app.logic.NotificationAudio
import com.sonara.app.service.Sounder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Sonara plays through another stream, so its loudness must still follow the notification volume. */
class VolumeTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val context = inst.targetContext
    private val audio = context.getSystemService(AudioManager::class.java)

    @Test fun notificationVolumeIsKept() {
        assumeTrue(audio.getStreamVolume(AudioManager.STREAM_NOTIFICATION) > 0)
        assumeTrue(audio.getStreamVolume(AudioManager.STREAM_RING) > 0)
        val wanted = Sounder.amplitude(context, AudioManager.STREAM_NOTIFICATION)
        val ring = Sounder.amplitude(context, AudioManager.STREAM_RING)
        val gain = Sounder.ringGain(context)
        inst.sendStatus(2, android.os.Bundle().apply {
            putString("stream", "\nwanted=$wanted ring=$ring gain=$gain boostMb=${NotificationAudio.boostMb(gain)}\n")
        })
        assertTrue(wanted > 0f && wanted <= 1f)
        assertEquals(wanted, ring * gain, wanted * .01f)
    }

    /** The boost has to be available, otherwise a low ring volume makes notifications quieter. */
    @Test fun boostIsSupported() {
        val session = audio.generateAudioSessionId()
        val effect = LoudnessEnhancer(session)
        try {
            effect.setTargetGain(400)
            assertEquals(AudioEffect.SUCCESS, effect.setEnabled(true))
            assertEquals(400f, effect.targetGain, 1f)
        } finally { effect.release() }
    }
}
