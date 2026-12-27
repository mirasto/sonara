package com.sonara.app.service

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.RingtoneManager
import android.net.Uri
import android.os.SystemClock
import android.system.Os
import com.sonara.app.data.Prefs
import com.sonara.app.logic.LoudnessMeter
import com.sonara.app.logic.SoundLoudness
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Remembers how loud each notification sound file is. Playback only reads stored results.
 * A missing one is measured in the background, so an alert never waits.
 */
internal object SoundLevel {
    private const val MAX_AUDIO_US = 30_000_000L // Alerts stop after 30 seconds
    private const val MAX_WORK_MS = 20_000L
    private const val PREVIEW_WAIT_MS = 3_000L
    private const val CODEC_WAIT_US = 10_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val oneAtATime = Mutex()
    private val running = ConcurrentHashMap<String, Job>()
    // Files that could not be decoded. Tried again after a restart, the cause may be temporary.
    private val failed = ConcurrentHashMap<String, String>()

    // Kept apart from the settings: this is neither backed up nor a reference to a sound in use.
    private fun store(context: Context) =
        context.applicationContext.getSharedPreferences("sound_levels", Context.MODE_PRIVATE)

    /** Player gain from 0 to 1 that keeps a loud file at the level of the phone's sounds. */
    fun gain(context: Context, uri: Uri): Float {
        val phone = phoneSound(context)
        if (isBuiltIn(uri, phone)) return 1f
        return SoundLoudness.gain(level(context, uri), phone?.takeIf { isBuiltIn(it) }?.let { level(context, it) })
    }

    /** Stored loudness, or null while it is unknown. Starts a measurement when needed. */
    fun level(context: Context, uri: Uri): Float? {
        val stamp = stamp(context, uri) ?: return null
        stored(context, uri, stamp)?.let { return it }
        if (failed[uri.toString()] != stamp) measureLater(context, uri)
        return null
    }

    /** Measure sounds before a preview, which can wait a little. */
    suspend fun prepare(context: Context, uri: String) = withContext(Dispatchers.IO) {
        withTimeoutOrNull(PREVIEW_WAIT_MS) {
            sounds(context, listOf(uri)).filter { level(context, it) == null }
                .mapNotNull { running[it.toString()] }.joinAll()
        }
        Unit
    }

    /** Measure every sound in use, including those chosen in earlier versions, and forget the rest. */
    fun refresh(context: Context) {
        scope.launch {
            runCatching {
                val prefs = Prefs.get(context)
                val used = sounds(context, prefs.appSounds() + prefs.notifSoundUri)
                val names = used.map { it.toString() }.toSet()
                val store = store(context)
                val old = store.all.keys - names
                if (old.isNotEmpty()) store.edit().apply { old.forEach { remove(it) } }.apply()
                used.forEach { level(context, it) }
            }
        }
    }

    fun clear(context: Context) {
        store(context).edit().clear().apply()
        failed.clear()
    }

    /** The files to measure for [chosen] sounds, plus the phone's sound they are compared with. */
    private fun sounds(context: Context, chosen: List<String>): List<Uri> {
        val phone = phoneSound(context)
        val files = chosen.filter { it.isNotBlank() }.map { Uri.parse(it) } + listOfNotNull(phone)
        return files.filter { it == phone || !isBuiltIn(it, phone) }.distinct()
    }

    private fun phoneSound(context: Context): Uri? = runCatching {
        RingtoneManager.getActualDefaultRingtoneUri(context, RingtoneManager.TYPE_NOTIFICATION)
    }.getOrNull()

    /** The address of the default sound stands for [phone], which may itself be the user's file. */
    private fun isBuiltIn(uri: Uri, phone: Uri? = null): Boolean {
        val actual = if (RingtoneManager.isDefault(uri)) phone ?: return true else uri
        return SoundLoudness.isBuiltIn(actual.scheme, actual.authority, actual.path)
    }

    /** Changes when another file appears behind the same address. Null when it cannot be opened. */
    private fun stamp(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.openAssetFileDescriptor(uri, "r")?.use {
            val stat = Os.fstat(it.fileDescriptor)
            "${stat.st_size}.${it.startOffset}.${stat.st_mtim.tv_sec}.${stat.st_mtim.tv_nsec}"
        }
    }.getOrNull()

    private fun stored(context: Context, uri: Uri, stamp: String): Float? {
        val value = store(context).getString(uri.toString(), null) ?: return null
        return if (value.substringBefore(' ') == stamp) value.substringAfter(' ').toFloatOrNull() else null
    }

    private fun measureLater(context: Context, uri: Uri) {
        val app = context.applicationContext
        val key = uri.toString()
        running.computeIfAbsent(key) {
            scope.launch {
                try {
                    oneAtATime.withLock {
                        // Read first: a file replaced meanwhile then gets a new measurement.
                        val stamp = stamp(app, uri) ?: return@withLock
                        if (stored(app, uri, stamp) != null) return@withLock
                        val lufs = runCatching { measure(app, uri) }.getOrNull()
                        if (lufs == null) failed[key] = stamp
                        else store(app).edit().putString(key, "$stamp $lufs").apply()
                    }
                } finally { running.remove(key) }
            }
        }
    }

    /** Decode the part of a sound that an alert can play. Null when there is no readable audio. */
    private fun measure(context: Context, uri: Uri): Float? {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { extractor.setDataSource(it) } ?: return null
            val track = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME).orEmpty().startsWith("audio/")
            } ?: return null
            extractor.selectTrack(track)
            val source = extractor.getTrackFormat(track)
            // System sounds may carry vibration as extra channels after the audible ones.
            val haptic = source.number(MediaFormat.KEY_HAPTIC_CHANNEL_COUNT, 0)
            val decoder = MediaCodec.createDecoderByType(checkNotNull(source.getString(MediaFormat.KEY_MIME)))
            codec = decoder
            decoder.configure(source, null, null, 0)
            decoder.start()
            return decode(extractor, decoder, haptic)
        } finally {
            runCatching { codec?.release() }
            extractor.release()
        }
    }

    private fun decode(extractor: MediaExtractor, codec: MediaCodec, haptic: Int): Float? {
        val deadline = SystemClock.elapsedRealtime() + MAX_WORK_MS
        val info = MediaCodec.BufferInfo()
        var meter: LoudnessMeter? = null
        var layout = Triple(0, 0, 0)
        var inputDone = false
        while (SystemClock.elapsedRealtime() < deadline) {
            var fed = false
            if (!inputDone) {
                val index = codec.dequeueInputBuffer(0)
                if (index >= 0) {
                    fed = true
                    val size = extractor.readSampleData(checkNotNull(codec.getInputBuffer(index)), 0)
                    inputDone = size < 0 || extractor.sampleTime >= MAX_AUDIO_US
                    if (inputDone) codec.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                    else {
                        codec.queueInputBuffer(index, 0, size, extractor.sampleTime, 0)
                        extractor.advance()
                    }
                }
            }
            val index = codec.dequeueOutputBuffer(info, if (fed) 0 else CODEC_WAIT_US)
            if (index < 0) continue
            if (info.size > 0) {
                val format = codec.getOutputFormat(index)
                val next = Triple(format.getInteger(MediaFormat.KEY_SAMPLE_RATE),
                    format.getInteger(MediaFormat.KEY_CHANNEL_COUNT),
                    format.number(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT))
                val audible = (next.second - haptic).coerceAtLeast(1)
                // A few decoders correct the format after the first buffer. Start again then.
                if (meter == null || next != layout) meter = LoudnessMeter(next.first, audible)
                layout = next
                val data = checkNotNull(codec.getOutputBuffer(index)).order(ByteOrder.LITTLE_ENDIAN)
                data.position(info.offset).limit(info.offset + info.size)
                read(data, next.third, next.second, audible, meter)
            }
            codec.releaseOutputBuffer(index, false)
            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
        }
        return meter?.integrated()
    }

    private fun read(data: ByteBuffer, encoding: Int, channels: Int, audible: Int, meter: LoudnessMeter) {
        val bytes = when (encoding) {
            AudioFormat.ENCODING_PCM_16BIT -> 2
            AudioFormat.ENCODING_PCM_FLOAT -> 4
            AudioFormat.ENCODING_PCM_8BIT -> 1
            else -> error("Unsupported PCM encoding")
        }
        while (data.remaining() >= bytes * channels) for (channel in 0 until channels) {
            val sample = when (bytes) {
                2 -> data.getShort() / 32768f
                4 -> data.getFloat()
                else -> ((data.get().toInt() and 0xff) - 128) / 128f
            }
            if (channel < audible) meter.add(sample)
        }
    }

    private fun MediaFormat.number(key: String, missing: Int) = if (containsKey(key)) getInteger(key) else missing
}
