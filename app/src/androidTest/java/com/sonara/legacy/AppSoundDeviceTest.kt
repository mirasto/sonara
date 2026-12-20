package com.sonara.legacy

import android.net.Uri
import androidx.test.platform.app.InstrumentationRegistry
import com.sonara.legacy.data.Prefs
import com.sonara.legacy.service.Sounder
import com.sonara.legacy.ui.copySoundFile
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class AppSoundDeviceTest {
    @Test fun separateFilesAndPlayback() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = Prefs.get(context)
        val volume = prefs.notifVolume
        val packages = listOf("test.sonara_legacy.chat", "test.sonara_legacy.sms")
        val source = File.createTempFile("tone", ".wav", context.cacheDir)
        try {
            prefs.notifVolume = 0f
            for ((index, pkg) in packages.withIndex()) {
                source.writeTestWav(8000 + index * 4000)
                val uri = checkNotNull(copySoundFile(context, Uri.fromFile(source), pkg))
                prefs.setAppSound(pkg, uri)
            }
            assertTrue(source.delete())
            val saved = packages.map { Prefs(context).appSound(it) }
            assertNotEquals(saved.first(), saved.last())
            val files = saved.map { File(checkNotNull(Uri.parse(it).path)) }
            assertNotEquals(files.first().length(), files.last().length())
            for (uri in saved) {
                assertTrue(Sounder.testNotif(context, uri))
                Sounder.stopPreview()
            }
            prefs.setAppSound(packages.first(), "")
            assertEquals("", prefs.appSound(packages.first()))
            assertEquals(saved.last(), prefs.appSound(packages.last()))
        } finally {
            Sounder.stopPreview()
            prefs.notifVolume = volume
            source.delete()
            for (pkg in packages) {
                prefs.setAppSound(pkg, "")
                File(context.filesDir, "app-sounds/$pkg").deleteRecursively()
            }
        }
    }
}

// A silent, mono PCM stream for device tests. No bundled recordings required.
internal fun File.writeTestWav(samples: Int = 16000) {
    val bytes = samples * 2
    val wav = java.nio.ByteBuffer.allocate(44 + bytes).order(java.nio.ByteOrder.LITTLE_ENDIAN)
    wav.put("RIFF".toByteArray()).putInt(36 + bytes).put("WAVEfmt ".toByteArray())
    wav.putInt(16).putShort(1).putShort(1).putInt(8000).putInt(16000).putShort(2).putShort(16)
    wav.put("data".toByteArray()).putInt(bytes)
    writeBytes(wav.array())
}
