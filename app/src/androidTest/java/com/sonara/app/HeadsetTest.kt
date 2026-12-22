package com.sonara.app

import android.media.AudioDeviceInfo
import android.media.AudioManager
import androidx.test.platform.app.InstrumentationRegistry
import com.sonara.app.service.Sounder
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class HeadsetTest {

    @Test fun notificationRoute() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val context = inst.targetContext
        assumeTrue(context.packageName.endsWith(".qa110"))
        val args = InstrumentationRegistry.getArguments()
        val audio = context.getSystemService(AudioManager::class.java)
        val outputs = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).map { it.type }
        val expected = when (args.getString("headset")) {
            "bt" -> setOf(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLE_HEADSET)
            "wired" -> setOf(AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
                AudioDeviceInfo.TYPE_USB_HEADSET)
            else -> outputs.toSet()
        }
        val initial = audio.getStreamVolume(AudioManager.STREAM_NOTIFICATION)
        val volume = if (args.getString("audible") == "true") .4f else 0f
        assertTrue("Missing requested headset. Outputs=$outputs", outputs.any { it in expected })
        val tone = java.io.File.createTempFile("route", ".wav", context.cacheDir)
        try {
            tone.writeTestWav()
            assertTrue(Sounder.testNotif(context, android.net.Uri.fromFile(tone).toString(), volume))
            Thread.sleep(300)
            val route = Sounder.routedOutput()
            val message = "outputs=$outputs routed=$route notificationVolume=$initial mediaVolume=${audio.getStreamVolume(AudioManager.STREAM_MUSIC)} ringer=${audio.ringerMode} muted=${audio.isStreamMute(AudioManager.STREAM_NOTIFICATION)}"
            inst.sendStatus(2, android.os.Bundle().apply { putString("stream", "\n$message\n") })
            assertTrue(message, route in expected)
            assertEquals(initial, audio.getStreamVolume(AudioManager.STREAM_NOTIFICATION))
            if (volume > 0) Thread.sleep(900)
        } finally {
            Sounder.stopPreview()
            tone.delete()
        }
    }
}
