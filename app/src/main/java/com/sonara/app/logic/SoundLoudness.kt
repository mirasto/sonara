package com.sonara.app.logic

import kotlin.math.PI
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.tan

/** Lowers loud audio files to the level of the phone's own notification sounds. */
object SoundLoudness {
    /** Result for a file without audible content. */
    const val SILENCE = -70f

    /** Level of the phone's sounds when its default sound is missing or cannot be measured. */
    const val DEFAULT_REFERENCE = -20f

    // An odd system sound must neither mute custom sounds nor leave loud ones untouched.
    private const val MIN_REFERENCE = -28f
    private const val MAX_REFERENCE = -14f
    private const val UNUSABLE_REFERENCE = -45f

    /** A typical mastered track. Used until a file is measured, or when it cannot be. */
    const val ASSUMED = -12f
    private const val MAX_CUT = 24f

    /**
     * Player gain for a sound of [lufs], or null when its loudness is unknown.
     * Never above 1: quiet files stay as they are.
     */
    fun gain(lufs: Float?, reference: Float?): Float {
        val target = reference?.takeIf { it.isFinite() && it > UNUSABLE_REFERENCE }
            ?.coerceIn(MIN_REFERENCE, MAX_REFERENCE) ?: DEFAULT_REFERENCE
        val level = lufs?.takeIf { it.isFinite() } ?: ASSUMED
        return 10f.pow(-(level - target).coerceIn(0f, MAX_CUT) / 20f)
    }

    /** Sounds shipped with the phone keep their level. Everything else may be a loud file. */
    fun isBuiltIn(scheme: String?, authority: String?, path: String?): Boolean = when (scheme) {
        // Android may put a user id before the authority: 0@media.
        "content" -> authority?.substringAfterLast('@') == "media" && path.orEmpty().startsWith("/internal/")
        "file" -> SYSTEM_FOLDERS.any { path.orEmpty().startsWith(it) }
        else -> false
    }

    private val SYSTEM_FOLDERS = listOf("/system/", "/system_ext/", "/product/", "/vendor/", "/odm/")
}

/**
 * Integrated loudness by ITU-R BS.1770-4: K-weighting, 400 ms blocks every 100 ms and two gates.
 * Two deviations suit alerts. A mono file counts as two equal channels, because Android plays it
 * on both. A sound shorter than one block is padded with silence.
 */
class LoudnessMeter(rate: Int, private val channels: Int) {
    private val step = rate / 10
    private val shelf: DoubleArray
    private val highPass: DoubleArray
    // Two delayed values for each of the two filters, per channel.
    private val state = DoubleArray(channels * 4)
    private val steps = ArrayList<Double>()
    private var energy = 0.0
    private var frames = 0
    private var channel = 0

    init {
        require(rate in 4_000..768_000 && channels > 0)
        // Analog prototypes of the K-weighting filters, valid at any sample rate.
        var k = tan(PI * 1681.974450955533 / rate)
        var q = 0.7071752369554196
        val vh = 10.0.pow(3.999843853973347 / 20)
        val vb = vh.pow(0.4996667741545416)
        var a0 = 1 + k / q + k * k
        shelf = doubleArrayOf((vh + vb * k / q + k * k) / a0, 2 * (k * k - vh) / a0,
            (vh - vb * k / q + k * k) / a0, 2 * (k * k - 1) / a0, (1 - k / q + k * k) / a0)
        k = tan(PI * 38.13547087602444 / rate)
        q = 0.5003270373238773
        a0 = 1 + k / q + k * k
        highPass = doubleArrayOf(1.0, -2.0, 1.0, 2 * (k * k - 1) / a0, (1 - k / q + k * k) / a0)
    }

    private fun filter(c: DoubleArray, at: Int, x: Double): Double {
        val y = c[0] * x + state[at]
        state[at] = c[1] * x - c[3] * y + state[at + 1]
        state[at + 1] = c[2] * x - c[4] * y
        return y
    }

    /** Add one interleaved sample, where 1 is full scale. */
    fun add(sample: Float) {
        // One damaged value would stay in the filters forever.
        val x = if (sample.isFinite()) sample.coerceIn(-4f, 4f).toDouble() else 0.0
        val y = filter(highPass, channel * 4 + 2, filter(shelf, channel * 4, x))
        energy += y * y
        if (++channel < channels) return
        channel = 0
        if (++frames < step) return
        steps += energy / step
        energy = 0.0
        frames = 0
    }

    /** Loudness in LUFS, [SoundLoudness.SILENCE] for silence, or null without any audio. */
    fun integrated(): Float? {
        if (steps.isEmpty() && frames == 0) return null
        val weight = if (channels == 1) 2.0 else 1.0
        val blocks = (if (steps.size < 4) listOf((steps.sum() + energy / step) / 4)
            else steps.windowed(4) { it.sum() / 4 }).map { it * weight }
        val audible = blocks.filter { lufs(it) > SoundLoudness.SILENCE }
        if (audible.isEmpty()) return SoundLoudness.SILENCE
        val gate = lufs(audible.average()) - 10
        return lufs(audible.filter { lufs(it) > gate }.average()).toFloat()
    }

    private fun lufs(power: Double) = -0.691 + 10 * log10(power)
}
