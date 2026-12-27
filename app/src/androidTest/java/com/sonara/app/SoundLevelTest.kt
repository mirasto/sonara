package com.sonara.app

import android.content.Context
import android.media.RingtoneManager
import android.net.Uri
import android.os.Bundle
import androidx.test.platform.app.InstrumentationRegistry
import com.sonara.app.logic.SoundLoudness
import com.sonara.app.service.SoundLevel
import com.sonara.app.service.Sounder
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Uses generated tones and the phone's built-in sounds only. Nothing is audible. */
class SoundLevelTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val context: Context = inst.targetContext

    private fun report(text: String) =
        inst.sendStatus(2, Bundle().apply { putString("stream", "\n$text\n") })

    /** A stereo 997 Hz tone, whose loudness in LUFS equals its peak in dBFS. */
    private fun File.writeTone(amplitude: Double, seconds: Double = 2.0) {
        val frames = (48_000 * seconds).toInt()
        val wav = ByteBuffer.allocate(44 + frames * 4).order(ByteOrder.LITTLE_ENDIAN)
        wav.put("RIFF".toByteArray()).putInt(36 + frames * 4).put("WAVEfmt ".toByteArray())
        wav.putInt(16).putShort(1).putShort(2).putInt(48_000).putInt(192_000).putShort(4).putShort(16)
        wav.put("data".toByteArray()).putInt(frames * 4)
        for (i in 0 until frames) {
            val value = (amplitude * 32767 * sin(2 * PI * 997 * i / 48_000)).toInt().toShort()
            wav.putShort(value).putShort(value)
        }
        writeBytes(wav.array())
    }

    private fun withFile(block: (File, Uri) -> Unit) {
        val file = File.createTempFile("level", ".wav", context.cacheDir)
        try { block(file, Uri.fromFile(file)) } finally {
            Sounder.stopPreview()
            file.delete()
            SoundLevel.refresh(context)
        }
    }

    private fun measured(uri: Uri): Float? {
        runBlocking { SoundLevel.prepare(context, uri.toString()) }
        return SoundLevel.level(context, uri)
    }

    @Test fun loudFileIsLoweredAndQuietOneIsNot() = withFile { file, uri ->
        file.writeTone(1.0)
        assertEquals(0f, measured(uri)!!, .5f)
        val loud = SoundLevel.gain(context, uri)
        report("Loud tone gain=$loud")
        assertTrue("$loud", loud > .05f && loud < .25f)
        // Another file at the same address must be measured again.
        file.writeTone(.01, seconds = 1.0)
        assertEquals(-40f, measured(uri)!!, .5f)
        assertEquals(1f, SoundLevel.gain(context, uri), 0f)
    }

    @Test fun unmeasuredFilePlaysAtOnce() = withFile { file, uri ->
        file.writeTone(1.0, seconds = 20.0)
        val gain = SoundLevel.gain(context, uri)
        assertTrue("$gain", gain > 0f && gain < 1f)
        assertTrue(Sounder.testNotif(context, uri.toString(), volume = 0f))
    }

    @Test fun damagedFileGetsAModerateLevel() = withFile { file, uri ->
        file.writeText("not audio")
        assertNull(measured(uri))
        val gain = SoundLevel.gain(context, uri)
        assertTrue("$gain", gain > 0f && gain < 1f)
    }

    /** Prints the loudness of the phone's own notification sounds to check the chosen limits. */
    @Test fun phoneSoundsAreMeasuredAndUnchanged() {
        val manager = RingtoneManager(context).apply { setType(RingtoneManager.TYPE_NOTIFICATION) }
        val sounds = ArrayList<Pair<String, Uri>>()
        val cursor = manager.cursor
        while (cursor.moveToNext()) {
            val uri = manager.getRingtoneUri(cursor.position)
            if (SoundLoudness.isBuiltIn(uri.scheme, uri.authority, uri.path))
                sounds += cursor.getString(RingtoneManager.TITLE_COLUMN_INDEX) to uri
        }
        assumeTrue(sounds.isNotEmpty())
        val levels = sounds.map { (title, uri) ->
            SoundLevel.level(context, uri)
            var level: Float? = null
            for (attempt in 1..100) {
                level = SoundLevel.level(context, uri)
                if (level != null) break
                Thread.sleep(50)
            }
            assertEquals(title, 1f, SoundLevel.gain(context, uri), 0f)
            title to level
        }
        val known = levels.mapNotNull { it.second }.sorted()
        report(levels.joinToString("\n") { "${it.first}: ${it.second} LUFS" } +
            "\nmeasured ${known.size} of ${levels.size}, median ${known.getOrNull(known.size / 2)}")
        val default = RingtoneManager.getActualDefaultRingtoneUri(context, RingtoneManager.TYPE_NOTIFICATION)
        report("Default sound: ${default?.takeIf { SoundLoudness.isBuiltIn(it.scheme, it.authority, it.path) }
            ?.let { SoundLevel.level(context, it) }} LUFS")
        SoundLevel.refresh(context)
        assertTrue("No built-in sound could be measured", known.isNotEmpty())
    }
}
