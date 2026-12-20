package com.sonara.legacy.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import com.sonara.legacy.logic.Event
import android.os.SystemClock
import android.media.MediaPlayer
import android.media.RingtoneManager
import com.sonara.legacy.logic.NotificationAudio
import android.net.Uri
import com.sonara.legacy.logic.Modes
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import com.sonara.legacy.data.Prefs
import com.sonara.legacy.ui.MainActivity

/**
 * Play allowed alerts while Do Not Disturb is active.
 * Use the notification audio stream and the configured vibration mode.
 * MIRROR posts a summary on the channel allowed through Do Not Disturb.
 */
object Sounder {
    const val MIRROR_CHANNEL = "sonara_legacy_mirror_v2"
    const val MIRROR_MUTED_CHANNEL = "sonara_legacy_mirror_muted_v1"
    const val STATUS_CHANNEL = "sonara_legacy_status_v1"
    const val STATUS_ID = 1
    private val handler = Handler(Looper.getMainLooper())
    private var mirrorId = 7000
    // Cache the most recent status to avoid redundant updates.
    @Volatile private var lastStatusText: String? = null

    fun ensureChannel(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(STATUS_CHANNEL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(
                    STATUS_CHANNEL, "Статус Sonara", NotificationManager.IMPORTANCE_MIN
                ).apply {
                    description = "Стан служби сповіщень"
                    setShowBadge(false)
                }
            )
        }
        nm.deleteNotificationChannel("sonara_legacy_mirror_v1")
        if (nm.getNotificationChannel(MIRROR_MUTED_CHANNEL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(
                    MIRROR_MUTED_CHANNEL, "Дозволені без звуку", NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Додаткові сповіщення без повторного звуку"
                    setBypassDnd(true)
                    setSound(null, null)
                    enableVibration(false)
                }
            )
        }
        if (nm.getNotificationChannel(MIRROR_CHANNEL) != null) return
        val ch = NotificationChannel(
            MIRROR_CHANNEL, "Дозволені сповіщення", NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Звук сповіщень, дозволених Sonara"
            setBypassDnd(true)
            enableVibration(true)
            setSound(
                builtinUri(context, ring = false),
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
        }
        nm.createNotificationChannel(ch)
    }

    /** Ongoing service notification with quick mode controls. */
    fun showStatus(context: Context) {
        ensureChannel(context)
        val prefs = Prefs.get(context)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val pi = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val effective = Modes.effective(prefs)
        val night = Modes.isNightNow(prefs)
        val manual = night && Modes.overrideActive(prefs)
        val text = buildString {
            append("Режим: ${Modes.label(effective)}")
            when {
                manual -> append(" · вручну до ${Modes.formatTime(prefs.nightEnd)}")
                night -> append(" · ніч до ${Modes.formatTime(prefs.nightEnd)}")
                prefs.nightEnabled -> append(" · ніч із ${Modes.formatTime(prefs.nightStart)}")
            }
        }
        // Skip unchanged status updates on the minute tick.
        if (text == lastStatusText) return
        lastStatusText = text
        val builder = Notification.Builder(context, STATUS_CHANNEL)
            .setSmallIcon(com.sonara.legacy.R.drawable.ic_stat_bell)
            .setContentTitle("Sonara активна")
            .setContentText(text)
            .setContentIntent(pi)
            .setOngoing(true)
            .setShowWhen(false)
        listOf(Modes.NORMAL, Modes.VIBRATE, Modes.SILENT).forEachIndexed { i, mode ->
            val label = (if (mode == effective) "● " else "") + Modes.label(mode)
            // Use a distinct action and request code per mode to avoid PendingIntent collisions.
            val actionPi = PendingIntent.getBroadcast(
                context, 100 + i,
                Intent(context, QuickModeReceiver::class.java)
                    .setAction(QuickModeReceiver.ACTION_PREFIX + mode)
                    .setPackage(context.packageName)
                    .putExtra("mode", mode),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(Notification.Action.Builder(null, label, actionPi).build())
        }
        nm.notify(STATUS_ID, builder.build())
    }

    fun hideStatus(context: Context) {
        lastStatusText = null
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.cancel(STATUS_ID)
    }

    /** Recreate the channel after policy access changes. */
    fun recreateChannel(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.deleteNotificationChannel(MIRROR_CHANNEL)
        ensureChannel(context)
    }

    // Background writes and main-thread callbacks share this field.
    @Volatile private var player: MediaPlayer? = null
    private var ringVibrator: Vibrator? = null
    @Volatile private var ringing = false
    private val stopRingRunnable = Runnable { stopRingingInternal() }

    /** System sound defaults. */
    fun builtinUri(context: Context, ring: Boolean): Uri = RingtoneManager.getDefaultUri(
        if (ring) RingtoneManager.TYPE_RINGTONE else RingtoneManager.TYPE_NOTIFICATION
    )

    /**
     * Try the selected sound first, then the Android default.
     * Use fallback sources because theme files
     * may live in protected storage that the app cannot access.
     */
    private fun candidates(context: Context, prefUri: String, ring: Boolean, custom: String = ""): Sequence<Uri> = sequence {
        for (source in NotificationAudio.sources(custom, prefUri)) yield(Uri.parse(source))
        yield(builtinUri(context, ring))

        // Query Android only when all preferred sources failed to play.
        val type = if (ring) RingtoneManager.TYPE_RINGTONE else RingtoneManager.TYPE_NOTIFICATION
        runCatching { RingtoneManager.getActualDefaultRingtoneUri(context, type) }
            .getOrNull()?.let { yield(it) }

        // Close the cursor before yielding: the player stops iterating on first success.
        val fallback = mutableListOf<Uri>()
        runCatching {
            val manager = RingtoneManager(context)
            manager.setType(type)
            manager.cursor.use { cursor ->
                while (fallback.size < 3 && cursor.moveToNext()) {
                    runCatching { manager.getRingtoneUri(cursor.position) }.getOrNull()?.let(fallback::add)
                }
            }
        }
        yieldAll(fallback)
    }

    private var focusRequest: AudioFocusRequest? = null
    private var focusContext: Context? = null
    private var playbackGen = 0L
    // Android requires an explicit audio focus listener.
    private val focusListener = AudioManager.OnAudioFocusChangeListener { }
    // Always release focus, even if playback stops early.
    private val releaseFocusRunnable = Runnable { abandonFocus() }

    @Synchronized
    private fun requestFocus(context: Context, attrs: AudioAttributes, exclusive: Boolean) {
        abandonFocus()
        try {
            val appCtx = context.applicationContext
            val am = appCtx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val req = AudioFocusRequest.Builder(
                if (exclusive) AudioManager.AUDIOFOCUS_GAIN_TRANSIENT
                else AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK
            )
                .setAudioAttributes(attrs)
                .setOnAudioFocusChangeListener(focusListener, handler)
                .setWillPauseWhenDucked(false)
                .build()
            // Save the request first so we can release it
            // if requesting focus throws an exception.
            focusContext = appCtx
            focusRequest = req
            am.requestAudioFocus(req)
        } catch (_: Exception) {
        }
    }

    @Synchronized
    private fun abandonFocus() {
        handler.removeCallbacks(releaseFocusRunnable)
        val req = focusRequest ?: return
        focusRequest = null
        try {
            val am = focusContext?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            am?.abandonAudioFocusRequest(req)
        } catch (_: Exception) {
        }
    }

    /** Try each URI until MediaPlayer can open a source. */
    @Synchronized
    private fun startPlayer(context: Context, uris: Sequence<Uri>, loop: Boolean, volume: Float, usage: Int, track: Boolean = false): Boolean {
        val started = SystemClock.elapsedRealtime()
        stopPlayer()
        val gen = ++playbackGen
        val attrs = AudioAttributes.Builder()
            .setUsage(usage)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()
        for ((index, uri) in uris.withIndex()) {
            val mp = MediaPlayer()
            try {
                mp.setAudioAttributes(attrs)
                mp.setDataSource(context, uri)
                mp.isLooping = loop
                mp.setVolume(volume, volume)
                mp.prepare()
                mp.start()
                if (track) {
                    Diagnostics.record(Event.PLAY, SystemClock.elapsedRealtime() - started)
                    if (index > 0) Diagnostics.record(Event.FALLBACK)
                }
                player = mp
                if (!loop) {
                    mp.setOnCompletionListener { finished ->
                        runCatching { finished.release() }
                        onPlaybackFinished(gen, finished)
                    }
                    mp.setOnErrorListener { failed, _, _ ->
                        if (track) Diagnostics.record(Event.AUDIO_ERROR)
                        runCatching { failed.release() }
                        onPlaybackFinished(gen, failed)
                        true
                    }
                }
                // Calls request full focus. Notifications temporarily lower other audio.
                requestFocus(context, attrs, exclusive = loop)
                if (!loop) {
                    val durationMs = runCatching { mp.duration }.getOrDefault(-1)
                    val guardMs = if (durationMs in 1..60_000) durationMs + 1_000L else 10_000L
                    handler.postDelayed(releaseFocusRunnable, guardMs)
                }
                return true
            } catch (_: Exception) {
                if (track) Diagnostics.record(Event.SOURCE_ERROR)
                runCatching { mp.release() }
            }
        }
        if (track) Diagnostics.record(Event.AUDIO_ERROR)
        // No source could play, so no focus is needed.
        abandonFocus()
        return false
    }

    /** Release focus on completion or failure unless newer playback has started. */
    @Synchronized
    private fun onPlaybackFinished(gen: Long, mp: MediaPlayer) {
        if (gen != playbackGen) return // Newer playback owns the focus
        if (player === mp) player = null
        abandonFocus()
    }

    @Synchronized
    private fun stopPlayer() {
        handler.removeCallbacks(stopTestRunnable)
        playbackGen++
        player?.let { p ->
            runCatching { p.stop() }
            runCatching { p.release() }
        }
        player = null
        abandonFocus()
    }

    /**
     * Use the system call volume when playing the ringtone
     * during Do Not Disturb.
     */
    fun startRinging(context: Context) {
        stopRingingInternal()
        val prefs = Prefs.get(context)
        val quick = Modes.effective(prefs)
        if (quick == Modes.SILENT) return
        ringing = true
        val mode = prefs.callAlertMode
        val soundOn = quick == Modes.NORMAL && mode != "VIBRATE"
        val vibeOn = quick == Modes.VIBRATE || mode != "SOUND"
        if (soundOn) {
            startPlayer(
                context, candidates(context, prefs.callRingUri, ring = true),
                loop = true, volume = 1f, usage = AudioAttributes.USAGE_NOTIFICATION_RINGTONE, track = true,
            )
        }
        if (vibeOn) {
            @Suppress("DEPRECATION")
            val vibrator = context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            runCatching {
                vibrator.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 700, 800), 0))
            }
            ringVibrator = vibrator
        }
        // Always stop ringing after one minute.
        handler.postDelayed(stopRingRunnable, 60_000)
    }

    fun stopRinging(@Suppress("UNUSED_PARAMETER") context: Context) = stopRingingInternal()

    private fun stopRingingInternal() {
        ringing = false
        handler.removeCallbacks(stopRingRunnable)
        stopPlayer()
        runCatching { ringVibrator?.cancel() }
        ringVibrator = null
    }

    private val stopTestRunnable = Runnable { stopPlayer() }

    /** Tap again to stop the preview. It stops automatically after 15 seconds. */
    fun testCall(context: Context): Boolean {
        if (stopIfPlaying()) return true
        val prefs = Prefs.get(context)
        val ok = startPlayer(
            context, candidates(context, prefs.callRingUri, ring = true),
            loop = false, volume = 1f, usage = AudioAttributes.USAGE_NOTIFICATION_RINGTONE,
        )
        if (ok) handler.postDelayed(stopTestRunnable, 15_000)
        return ok
    }

    @Synchronized
    fun stopPreview() {
        if (handler.hasCallbacks(stopTestRunnable) && !ringing) stopPlayer()
    }

    @Synchronized
    fun testNotif(
        context: Context,
        custom: String = "",
        volume: Float = 1f,
    ): Boolean {
        if (ringing) return false
        if (handler.hasCallbacks(stopTestRunnable) && stopIfPlaying()) return true
        val prefs = Prefs.get(context)
        val ok = startPlayer(
            context, if (custom.isBlank()) candidates(context, prefs.notifSoundUri, ring = false)
            else sequenceOf(Uri.parse(custom)),
            loop = false, volume = volume, usage = AudioAttributes.USAGE_NOTIFICATION,
        )
        if (ok) handler.postDelayed(stopTestRunnable, 15_000)
        return ok
    }

    private fun stopIfPlaying(): Boolean {
        if (ringing) return false
        val playing = runCatching { player?.isPlaying == true }.getOrDefault(false)
        if (playing) {
            handler.removeCallbacks(stopTestRunnable)
            stopPlayer()
        }
        return playing
    }

    // Group bursts into a single audible alert.
    private const val ALERT_COOLDOWN_MS = 1200L
    @Volatile private var lastAlertAt = 0L
    @Volatile private var testBypass = false

    /**
     * Allow one alert per cooldown interval. Deliver simultaneous
     * notifications with one sound.
     */
    @Synchronized
    private fun shouldAlertNow(): Boolean {
        if (testBypass) return true
        val now = android.os.SystemClock.uptimeMillis()
        if (now - lastAlertAt < ALERT_COOLDOWN_MS) return false
        lastAlertAt = now
        return true
    }

    fun notifyAllowed(context: Context, appLabel: String, title: String, text: String, pkg: String = "") {
        val prefs = Prefs.get(context)
        val quick = Modes.effective(prefs)
        if (quick == Modes.SILENT) return
        if (ringing) return // Do not interrupt a call
        val custom = prefs.appSound(pkg)
        val audio = NotificationAudio.resolve(
            quick, prefs.notifAlertMode, prefs.soundMode == "MIRROR", shouldAlertNow(), custom.isNotBlank(),
        )
        // Use a quiet mirror when playing a custom sound.
        if (audio.mirror) postMirror(context, appLabel, title, text, silent = !audio.channelSound)
        if (audio.play) {
            startPlayer(
                context, candidates(context, prefs.notifSoundUri, ring = false, custom = custom),
                loop = false, volume = 1f, usage = AudioAttributes.USAGE_NOTIFICATION, track = true,
            )
        }
        if (audio.vibrate) {
            try {
                @Suppress("DEPRECATION")
                val vibrator = context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
                vibrator.vibrate(VibrationEffect.createOneShot(180, VibrationEffect.DEFAULT_AMPLITUDE))
            } catch (_: Exception) {
            }
        }
    }

    /** Test an alert through the normal delivery path. */
    fun testFullNotification(context: Context) {
        testBypass = true
        try {
            notifyAllowed(context, "Sonara", "Test", "Так звучить дозволене сповіщення")
        } finally {
            testBypass = false
        }
    }

    private fun postMirror(context: Context, appLabel: String, title: String, text: String, silent: Boolean) {
        ensureChannel(context)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val pi = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        // Keep hidden notification text off the lock screen.
        val publicVersion = Notification.Builder(context, MIRROR_CHANNEL)
            .setSmallIcon(com.sonara.legacy.R.drawable.ic_stat_bell)
            .setContentTitle("Sonara")
            .setContentText("Нове сповіщення")
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .build()
        val n = Notification.Builder(context, if (silent) MIRROR_MUTED_CHANNEL else MIRROR_CHANNEL)
            .setSmallIcon(com.sonara.legacy.R.drawable.ic_stat_bell)
            .setContentTitle(if (title.isNotBlank()) "$appLabel: $title" else appLabel)
            .setContentText(text.take(120))
            .setContentIntent(pi)
            .setAutoCancel(true)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion)
            .build()
        val id = ++mirrorId
        nm.notify(id, n)
        // Remove the temporary mirror after eight seconds.
        handler.postDelayed({ nm.cancel(id) }, 8_000)
    }
}
