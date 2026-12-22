package com.sonara.app.service

import com.sonara.app.AppLanguage.string as appString
import com.sonara.app.R
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioDeviceInfo
import android.media.AudioManager
import com.sonara.app.logic.Event
import android.os.SystemClock
import android.media.MediaPlayer
import android.media.RingtoneManager
import androidx.core.graphics.drawable.toBitmap
import com.sonara.app.logic.NotificationAudio
import android.net.Uri
import com.sonara.app.logic.Modes
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import com.sonara.app.data.Prefs
import com.sonara.app.ui.MainActivity

/**
 * Play allowed alerts while Do Not Disturb is active.
 * Use the notification audio stream and the configured vibration mode.
 */
object Sounder {
    const val TEST_CHANNEL = "sonara_tests_v1"
    const val STATUS_CHANNEL = "sonara_status_v1"
    const val STATUS_ID = 1
    private val handler = Handler(Looper.getMainLooper())
    private val testId = java.util.concurrent.atomic.AtomicInteger(7000)
    // Cache the most recent status to avoid redundant updates.
    @Volatile private var lastStatusText: String? = null

    fun refreshChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        val labels = listOf(
            Triple(STATUS_CHANNEL, appString(R.string.sonara_status), appString(R.string.notification_service_status)),
            Triple(TEST_CHANNEL, appString(R.string.sonara_tests), appString(R.string.test_the_app_s_action_and)),
        )
        for ((id, name, description) in labels) {
            val channel = manager.getNotificationChannel(id) ?: continue
            if (channel.name != name || channel.description != description) {
                channel.name = name
                channel.description = description
                manager.createNotificationChannel(channel)
            }
        }
        ensureChannel(context)
    }

    fun ensureChannel(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(STATUS_CHANNEL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(
                    STATUS_CHANNEL, appString(R.string.sonara_status), NotificationManager.IMPORTANCE_MIN
                ).apply {
                    description = appString(R.string.notification_service_status)
                    setShowBadge(false)
                }
            )
        }

        if (nm.getNotificationChannel(TEST_CHANNEL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(
                    TEST_CHANNEL, appString(R.string.sonara_tests), NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = appString(R.string.test_the_app_s_action_and)
                    setBypassDnd(true)
                    setSound(null, null)
                    enableVibration(false)
                }
            )
        }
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
        val effective = Modes.notificationMode(prefs)
        val night = Modes.isNightNow(prefs)
        val manual = night && Modes.overrideActive(prefs)
        val text = buildString {
            append(appString(R.string.status_mode, Modes.label(effective)))
            when {
                manual -> append(appString(R.string.status_manual_until, Modes.formatTime(prefs.nightEnd)))
                night -> append(appString(R.string.status_night_until, Modes.formatTime(prefs.nightEnd)))
                prefs.nightEnabled -> append(appString(R.string.status_night_from, Modes.formatTime(prefs.nightStart)))
            }
        }
        // Skip unchanged status updates on the minute tick.
        if (text == lastStatusText) return
        lastStatusText = text
        val builder = Notification.Builder(context, STATUS_CHANNEL)
            .setSmallIcon(com.sonara.app.R.drawable.ic_stat_bell)
            .setContentTitle(appString(R.string.sonara_is_active))
            .setContentText(text)
            .setContentIntent(pi)
            .setOngoing(true)
            .setShowWhen(false)
        Modes.choices.filterNot { it == effective }.forEachIndexed { i, mode ->
            val label = Modes.label(mode)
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

    // Background writes and main-thread callbacks share this field.
    @Volatile private var player: MediaPlayer? = null
    internal fun routedOutput(): Int? = try { player?.routedDevice?.type } catch (_: IllegalStateException) { null }
    private var ringVibrator: Vibrator? = null
    @Volatile private var ringing = false
    private val stopRingRunnable = Runnable { stopRingingInternal() }

    // Notification playback follows the phone default, including a silent default.
    internal fun candidates(context: Context, prefUri: String, ring: Boolean, custom: String = ""): Sequence<Uri> = sequence {
        for (source in NotificationAudio.sources(custom, prefUri)) yield(Uri.parse(source))
        if (!ring) {
            val type = RingtoneManager.TYPE_NOTIFICATION
            val actual = runCatching { RingtoneManager.getActualDefaultRingtoneUri(context, type) }
                .getOrElse { RingtoneManager.getDefaultUri(type) } ?: return@sequence
            yield(actual)
            val alias = RingtoneManager.getDefaultUri(type)
            if (alias != actual) yield(alias)
            return@sequence
        }

        // Query Android only when all preferred sources failed to play.
        val type = RingtoneManager.TYPE_RINGTONE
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

    // Keep notification volume and focus. Android makes the final routing decision.
    private fun headset(context: Context): AudioDeviceInfo? {
        val outputs = context.getSystemService(AudioManager::class.java)
            .getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        val wired = outputs.filter { it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
            it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES || it.type == AudioDeviceInfo.TYPE_USB_HEADSET }
        if (wired.isNotEmpty()) return wired.singleOrNull()
        return outputs.singleOrNull { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
            (android.os.Build.VERSION.SDK_INT >= 31 && it.type == AudioDeviceInfo.TYPE_BLE_HEADSET) }
    }

    /** Try each URI until MediaPlayer can open a source. */
    @Synchronized
    private fun startPlayer(context: Context, uris: Sequence<Uri>, loop: Boolean, volume: Float, usage: Int, track: Boolean = false): Boolean {
        val started = SystemClock.elapsedRealtime()
        stopPlayer()
        val gen = ++playbackGen
        // Some phones mirror USAGE_NOTIFICATION on the speaker even with a preferred
        // headset. Only use the media route while that headset is the actual output.
        val target = if (usage == AudioAttributes.USAGE_NOTIFICATION) headset(context) else null
        val gain = if (target == null) volume else {
            val audio = context.getSystemService(AudioManager::class.java)
            val stream = AudioManager.STREAM_NOTIFICATION
            val fraction = audio.getStreamVolume(stream).toFloat() / audio.getStreamMaxVolume(stream).coerceAtLeast(1)
            // Android may report a silent ringer during Sonara’s active priority mode.
            if (audio.isStreamMute(stream)) 0f
            else volume * fraction.coerceIn(0f, 1f)
        }
        val attrs = AudioAttributes.Builder()
            .setUsage(if (target != null) AudioAttributes.USAGE_MEDIA else usage)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()
        for ((index, uri) in uris.withIndex()) {
            val mp = MediaPlayer()
            try {
                mp.setAudioAttributes(attrs)
                mp.setDataSource(context, uri)
                mp.isLooping = loop
                if (target == null) mp.setVolume(volume, volume) else {
                    mp.setVolume(0f, 0f)
                    mp.addOnRoutingChangedListener(android.media.AudioRouting.OnRoutingChangedListener {
                        checkHeadsetRoute(mp, target.id, gain, gen)
                    }, handler)
                }
                mp.prepare()
                // The routing preference is advisory. Only the confirmed route can unmute playback.
                if (target != null) mp.setPreferredDevice(target)
                mp.start()
                if (target != null) handler.post { checkHeadsetRoute(mp, target.id, gain, gen) }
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

    @Synchronized
    private fun checkHeadsetRoute(mp: MediaPlayer, id: Int, gain: Float, gen: Long) {
        if (gen != playbackGen || player !== mp) return
        runCatching {
            val device = mp.routedDevice ?: return@runCatching mp.setVolume(0f, 0f)
            if (device.id == id) mp.setVolume(gain, gain) else stopPlayer()
        }.onFailure { stopPlayer() }
    }

    /** Release focus on completion or failure unless newer playback has started. */
    @Synchronized
    private fun onPlaybackFinished(gen: Long, mp: MediaPlayer) {
        if (gen != playbackGen) return // Newer playback owns the focus
        if (player === mp) player = null
        playing.value = null
        handler.removeCallbacks(stopTestRunnable)
        abandonFocus()
    }

    @Synchronized
    private fun stopPlayer() {
        playing.value = null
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
    private val playing = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    val preview: kotlinx.coroutines.flow.StateFlow<String?> = playing

    @Synchronized
    fun previewTone(context: Context, key: String, uri: String): String? {
        if (playing.value == key) {
            stopPreview()
            return null
        }
        if (ringing) return appString(R.string.call_in_progress)
        val audio = context.getSystemService(AudioManager::class.java)
        if (audio.getStreamVolume(AudioManager.STREAM_MUSIC) == 0) return appString(R.string.turn_up_the_media_volume)
        val sources = if (uri.isBlank()) candidates(context, "", false) else sequenceOf(Uri.parse(uri))
        if (!startPlayer(context, sources, false, 1f, AudioAttributes.USAGE_MEDIA)) {
            return if (uri.isBlank()) appString(R.string.check_your_android_notification_sound) else appString(R.string.couldn_t_open_this_sound)
        }
        playing.value = key
        handler.postDelayed(stopTestRunnable, 15_000)
        return null
    }

    /** Tap again to stop the preview. It stops automatically after 15 seconds. */
    @Synchronized
    fun testCall(context: Context, volume: Float = 1f): Boolean {
        if (ringing) return false
        if (handler.hasCallbacks(stopTestRunnable) && stopIfPlaying()) return true
        val prefs = Prefs.get(context)
        val ok = startPlayer(
            context, candidates(context, prefs.callRingUri, ring = true),
            loop = false, volume = volume, usage = AudioAttributes.USAGE_NOTIFICATION_RINGTONE,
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

    private val alerts = com.sonara.app.logic.AlertGate()

    fun notifyAllowed(context: Context, pkg: String) {
        val prefs = Prefs.get(context)
        if (ringing || prefs.mutedUntil(pkg) > System.currentTimeMillis()) return
        if (!alerts.accept(pkg, SystemClock.elapsedRealtime())) return
        render(context, prefs.appSound(pkg), false)
    }

    private fun render(context: Context, custom: String, test: Boolean) {
        if (ringing) return
        val prefs = Prefs.get(context)
        val audio = NotificationAudio.resolve(Modes.notificationMode(prefs), fresh = true)
        if (audio.play) {
            startPlayer(
                context, candidates(context, prefs.notifSoundUri, ring = false, custom = custom),
                loop = false, volume = 1f, usage = AudioAttributes.USAGE_NOTIFICATION, track = !test,
            )
        }
        if (audio.vibrate) {
            try {
                @Suppress("DEPRECATION")
                val vibrator = context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
                val effect = VibrationEffect.createOneShot(180, VibrationEffect.DEFAULT_AMPLITUDE)
                if (android.os.Build.VERSION.SDK_INT >= 33) {
                    vibrator.vibrate(effect, android.os.VibrationAttributes.createForUsage(
                        android.os.VibrationAttributes.USAGE_NOTIFICATION))
                } else {
                    @Suppress("DEPRECATION")
                    vibrator.vibrate(effect, AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION).build())
                }
            } catch (_: Exception) {
            }
        }
    }

    fun testFullNotification(context: Context) {
        if (!Prefs.get(context).testNotifications) return
        postTest(context, context.packageName, "Sonara", Modes.label(Modes.notificationMode(Prefs.get(context))))
        render(context, "", true)
    }

    /** A local simulation, never reposted under another application's identity. */
    suspend fun testApp(context: Context, pkg: String, label: String, action: String, uri: String): String {
        if (!Prefs.get(context).testNotifications) return appString(R.string.test_notifications_are_off)
        val manager = context.getSystemService(NotificationManager::class.java)
        if (!manager.areNotificationsEnabled()) return appString(R.string.allow_sonara_to_show_notifications)
        val result = com.sonara.app.logic.RuleEngine(context).preview(pkg, action)
        val prefs = Prefs.get(context)
        val reason = when {
            result.action == com.sonara.app.data.Action.BLOCK -> return appString(R.string.blocked_alt, result.source)
            ringing -> return appString(R.string.wait_for_the_call_to_end)
            result.action == com.sonara.app.data.Action.SILENCE -> appString(R.string.quiet, result.source)
            prefs.mutedUntil(pkg) > System.currentTimeMillis() -> appString(R.string.action_quiet)
            !prefs.enabled -> appString(R.string.filtering_is_off)
            !Dnd.controlsSound(context) -> appString(R.string.sound_replacement_is_off)
            else -> null
        }
        stopPreview()
        val outcome = reason ?: Modes.label(Modes.notificationMode(prefs))
        postTest(context, pkg, label, outcome)
        if (reason == null) render(context, uri, true)
        return appString(R.string.test_result, outcome)
    }

    private fun postTest(context: Context, pkg: String, appLabel: String, text: String) {
        ensureChannel(context)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val pi = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        // Keep hidden notification text off the lock screen.
        val publicVersion = Notification.Builder(context, TEST_CHANNEL)
            .setSmallIcon(com.sonara.app.R.drawable.ic_stat_bell)
            .setContentTitle("Sonara")
            .setContentText(appString(R.string.new_notification))
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .build()
        val n = Notification.Builder(context, TEST_CHANNEL)
            .setSmallIcon(com.sonara.app.R.drawable.ic_stat_bell)
            .setContentTitle(appString(R.string.app_test_title, appLabel))
            .setLargeIcon(runCatching { context.packageManager.getApplicationIcon(pkg).toBitmap(128, 128) }.getOrNull())
            .setContentText(text.take(120))
            .setContentIntent(pi)
            .setAutoCancel(true)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion)
            .build()
        val id = testId.incrementAndGet()
        nm.notify(id, n)

        handler.postDelayed({ nm.cancel(id) }, 8_000)
    }
}
