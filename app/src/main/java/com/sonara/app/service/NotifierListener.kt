package com.sonara.app.service

import com.sonara.app.logic.LocalReset

import android.app.Notification
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.os.Build
import android.os.PowerManager
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.telephony.TelephonyManager
import com.sonara.app.data.Action
import com.sonara.app.data.Db
import com.sonara.app.data.NotifRecord
import com.sonara.app.data.Prefs
import com.sonara.app.logic.AlertOutcome
import com.sonara.app.logic.BackgroundNotice
import com.sonara.app.logic.ChannelAlert
import com.sonara.app.logic.Decision
import com.sonara.app.logic.DndMode
import com.sonara.app.logic.GroupAlert
import com.sonara.app.logic.NotificationText
import com.sonara.app.logic.RuleCache
import com.sonara.app.logic.RuleEngine
import com.sonara.app.AppLanguage.string as appString
import com.sonara.app.R
import com.sonara.app.choose
import com.sonara.app.ml.Ml
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import com.sonara.app.logic.Event
import android.os.SystemClock
import java.util.concurrent.ConcurrentHashMap

/** Apply a decision to each incoming notification. */
class NotifierListener : NotificationListenerService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var engine: RuleEngine
    /** [dismissed] means that the user or Sonara removed it, so its next version is a new alert. */
    private data class Seen(val content: String, val dismissed: Boolean = false)

    private val lastContent = ConcurrentHashMap<String, Seen>()
    private val labelCache = ConcurrentHashMap<String, String>()
    // Track only notifications snoozed by this service so we can restore them.
    private val ourSnoozes by lazy { SnoozeStore(this) }
    @Volatile private var prunedAt = 0L
    // Retain recently removed content for 20 seconds.
    // Some apps cancel and repost the same notification during updates.
    private val pendingForgets = ConcurrentHashMap<String, kotlinx.coroutines.Job>()

    companion object {
        // A long snooze hides persistent notifications.
        private const val SNOOZE_LONG_MS = 10L * 365 * 24 * 60 * 60 * 1000
        // Protect phone infrastructure to avoid disrupting calls.
        // Users may still block other system packages.
        private val PROTECTED_PKGS = setOf(
            "com.android.server.telecom", "com.android.phone",
        )
        private val dismissals = setOf(REASON_CLICK, REASON_CANCEL, REASON_CANCEL_ALL,
            REASON_LISTENER_CANCEL, REASON_LISTENER_CANCEL_ALL)
        private val connectionState = kotlinx.coroutines.flow.MutableStateFlow(false)
        val connection: kotlinx.coroutines.flow.StateFlow<Boolean> = connectionState
        val connected: Boolean get() = connectionState.value
        private val silencingState = kotlinx.coroutines.flow.MutableStateFlow(false)
        /** Android confirmed that it mutes the original notification sounds for Sonara. */
        val silencing: kotlinx.coroutines.flow.StateFlow<Boolean> = silencingState
        @Volatile var instance: NotifierListener? = null
            private set

        /** Recheck active notifications after rule changes. */
        fun requestSweep() {
            instance?.sweepActive()
        }

        /** Ask Android to connect the service again. Does nothing without notification access. */
        fun reconnect(context: Context) {
            if (connected || !hasAccess(context)) return
            try {
                requestRebind(ComponentName(context, NotifierListener::class.java))
            } catch (_: RuntimeException) {
            }
        }

        private fun hasAccess(context: Context) = context.packageName in
            androidx.core.app.NotificationManagerCompat.getEnabledListenerPackages(context)
    }

    override fun onCreate() {
        super.onCreate()
        engine = RuleEngine(this)
    }

    /**
     * Ask Android not to play sounds and vibration for notifications. Calls are not affected.
     * Android drops the request when this service disconnects, so original sounds return.
     */
    @Synchronized
    fun silenceOriginals(on: Boolean): Boolean {
        val active = try {
            if (on != silencingState.value) {
                if (on) requestListenerHints(HINT_HOST_DISABLE_NOTIFICATION_EFFECTS)
                else clearRequestedListenerHints()
            }
            on && currentListenerHints and HINT_HOST_DISABLE_NOTIFICATION_EFFECTS != 0
        } catch (_: RuntimeException) {
            false
        }
        silencingState.value = active
        return active
    }

    /**
     * Do Not Disturb can silence the system ringtone even when calls are allowed.
     * Play the ringtone here for calls that reach RINGING.
     * Blocked calls never reach that state.
     */
    private val callStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            val prefs = Prefs.get(ctx)
            when (intent.getStringExtra(TelephonyManager.EXTRA_STATE)) {
                TelephonyManager.EXTRA_STATE_RINGING ->
                    if (prefs.callRingtone && Dnd.mayMuteCalls(ctx)) {
                        Sounder.startRinging(ctx)
                    }
                else -> Sounder.stopRinging(ctx)
            }
        }
    }
    private var receiverRegistered = false

    /**
     * Refresh status each minute so scheduled mode changes
     * appear promptly in the notification shade.
     * Sounder skips updates if the text has not changed.
     */
    private val timeTickReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            updateStatusNote()
        }
    }
    private var tickRegistered = false

    private val dndReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            Dnd.syncExternalState(ctx)
            if (!Dnd.needsAccess(ctx)) Dnd.apply(ctx)
            updateStatusNote()
        }
    }
    private var dndRegistered = false

    override fun onListenerConnected() {
        Diagnostics.record(Event.CONNECT)
        connectionState.value = true
        silencingState.value = false
        instance = this
        Dnd.apply(this)
        updateStatusNote()
        if (!receiverRegistered) {
            val filter = IntentFilter(TelephonyManager.ACTION_PHONE_STATE_CHANGED)
            if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(callStateReceiver, filter, RECEIVER_EXPORTED)
            } else {
                registerReceiver(callStateReceiver, filter)
            }
            receiverRegistered = true
        }
        if (!tickRegistered) {
            val tickFilter = IntentFilter(Intent.ACTION_TIME_TICK).apply {
                addAction(Intent.ACTION_TIME_CHANGED)
                addAction(Intent.ACTION_TIMEZONE_CHANGED)
            }
            if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(timeTickReceiver, tickFilter, RECEIVER_NOT_EXPORTED)
            } else {
                registerReceiver(timeTickReceiver, tickFilter)
            }
            tickRegistered = true
        }
        if (!dndRegistered) {
            val dndFilter = IntentFilter(android.app.NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED)
            if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(dndReceiver, dndFilter, RECEIVER_NOT_EXPORTED)
            } else {
                registerReceiver(dndReceiver, dndFilter)
            }
            dndRegistered = true
        }
        // Updates of notifications that are already in the shade are not new alerts.
        for (sbn in try { activeNotifications } catch (_: Exception) { null }.orEmpty()) {
            if (sbn.packageName != packageName) lastContent.putIfAbsent(sbn.key, Seen(contentOf(sbn)))
        }
        runWithDatabase { Ml.ensureLoaded(Db.get(this@NotifierListener)) }
        prune(force = true)
        sweepActive()
    }

    override fun onListenerDisconnected() {
        Diagnostics.record(Event.DISCONNECT)
        connectionState.value = false
        silencingState.value = false
        instance = null
        Dnd.apply(this)
        if (receiverRegistered) {
            try { unregisterReceiver(callStateReceiver) } catch (_: Exception) {}
            receiverRegistered = false
        }
        if (tickRegistered) {
            try { unregisterReceiver(timeTickReceiver) } catch (_: Exception) {}
            tickRegistered = false
        }
        if (dndRegistered) {
            try { unregisterReceiver(dndReceiver) } catch (_: Exception) {}
            dndRegistered = false
        }
        Sounder.stopRinging(this)
        Sounder.hideStatus(this)
        reconnect(this)
    }

    /** Delete old unlabeled rows once a day. The service can stay connected for weeks. */
    private fun prune(force: Boolean = false) {
        val now = SystemClock.elapsedRealtime()
        if (!force && now - prunedAt < 24 * 60 * 60 * 1000L) return
        prunedAt = now
        val days = Prefs.get(this).autoPruneDays
        if (days <= 0) return
        runWithDatabase {
            Db.get(this).notifDao().pruneUnlabeled(System.currentTimeMillis() - days * 24L * 60 * 60 * 1000)
        }
    }

    /** Show or remove the ongoing service notification. */
    fun updateStatusNote() = Sounder.showStatus(this)

    /**
     * Apply current rules to active notifications, including persistent ones.
     * Do not add a second archive entry.
     */
    fun sweepActive() {
        val prefs = Prefs.get(this)
        if (!prefs.enabled && !prefs.quietMode && ourSnoozes.isEmpty()) return
        runWithDatabase {
            // Room updates the cache with a delay, and this sweep often follows a rule change.
            RuleCache.refresh(this)
            val quiet = hidesNotifications(prefs)
            val active = if (prefs.enabled || quiet) {
                try { activeNotifications } catch (_: Exception) { null }
            } else null
            for (sbn in active.orEmpty()) {
                if (sbn.packageName == packageName || isProtected(sbn)) continue
                val media = isMediaPlayback(sbn)
                val suppressForQuiet = DndMode.shouldSuppressNotification(quiet, isProtected = false, isAlarm = isAlarm(sbn), isMediaPlayback = media)
                // Only an explicit app rule can suppress media controls.
                if (media && !prefs.enabled) continue
                if (media && !explicitBlockRule(sbn.packageName)) continue
                if (suppressForQuiet || (prefs.enabled && !quiet && decideFor(sbn).action == Action.BLOCK)) {
                    try {
                        if (sbn.isClearable) cancelNotification(sbn.key)
                        else {
                            snoozeNotification(sbn.key, SNOOZE_LONG_MS)
                            ourSnoozes.add(sbn.key)
                        }
                    } catch (_: Exception) {
                    }
                }
            }
            // Restore notifications snoozed by Sonara when no rule blocks them.
            // Leave user snoozes alone.
            val snoozed = try { snoozedNotifications } catch (_: Exception) { null } ?: return@runWithDatabase
            ourSnoozes.sync(snoozed.map { it.key }, snoozed.filter { !it.isClearable }.map { it.key })
            for (sbn in snoozed) {
                if (sbn.packageName == packageName) continue
                if (sbn.key !in ourSnoozes) continue
                val media = isMediaPlayback(sbn)
                val shouldStayBlocked = when {
                    quiet -> DndMode.shouldSuppressNotification(true, isProtected(sbn), isAlarm(sbn), media)
                    !prefs.enabled -> false
                    media -> explicitBlockRule(sbn.packageName)
                    else -> !isProtected(sbn) && decideFor(sbn).action == Action.BLOCK
                }
                if (!shouldStayBlocked) {
                    try {
                        // It comes back as a known notification, not as a new alert.
                        lastContent[sbn.key] = Seen(contentOf(sbn))
                        snoozeNotification(sbn.key, 1_000)
                        ourSnoozes.remove(sbn.key)
                    } catch (_: Exception) {
                    }
                }
            }
        }
    }

    private fun hidesNotifications(prefs: Prefs) =
        DndMode.hidesNotifications(prefs.quietMode, silencing.value)

    // A locked or temporarily unavailable database must not terminate the listener.
    private fun runWithDatabase(work: suspend () -> Unit) {
        scope.launch {
            try {
                work()
            } catch (cancel: kotlinx.coroutines.CancellationException) {
                throw cancel
            } catch (_: Exception) {
                Diagnostics.record(Event.DATABASE_ERROR)
            }
        }
    }

    private fun titleOf(sbn: StatusBarNotification): String = NotificationText.title(sbn.notification.extras)

    private fun textOf(sbn: StatusBarNotification): String = NotificationText.text(sbn.notification.extras)

    private fun contentOf(sbn: StatusBarNotification) =
        "${sbn.packageName}|${NotificationText.messageTime(sbn.notification.extras)}|${titleOf(sbn)}|${textOf(sbn)}"

    private suspend fun decideFor(sbn: StatusBarNotification): Decision =
        engine.decide(sbn.packageName, titleOf(sbn), textOf(sbn), count = false)

    /** Decide on a new notification. If rules cannot be read, a sound is better than a missed alert. */
    private suspend fun decideOrAllow(pkg: String, title: String, text: String, count: Boolean): Decision = try {
        engine.decide(pkg, title, text, count)
    } catch (cancel: kotlinx.coroutines.CancellationException) {
        throw cancel
    } catch (_: Exception) {
        Diagnostics.record(Event.DATABASE_ERROR)
        Decision(Action.ALLOW, choose("Правила недоступні", "Rules unavailable"))
    }

    override fun onDestroy() {
        if (instance === this) onListenerDisconnected()
        scope.cancel()
        super.onDestroy()
    }

    /**
     * Protect incoming and active call notifications.
     * Call screening handles calls separately. Hiding a telephony
     * notification can interrupt a call.
     */
    private fun isProtected(sbn: StatusBarNotification): Boolean {
        if (sbn.notification.category == Notification.CATEGORY_CALL) return true
        return sbn.packageName in PROTECTED_PKGS
    }

    /** Alarms must remain visible and intact during full quiet mode. */
    private fun isAlarm(sbn: StatusBarNotification): Boolean =
        sbn.notification.category == Notification.CATEGORY_ALARM

    /**
     * Detect media controls by transport category or MediaSession.
     * Skip archiving and playback for these controls.
     * Ignore default actions and ML decisions for media.
     * Only an explicit app block applies.
     */
    private fun isMediaPlayback(sbn: StatusBarNotification): Boolean {
        if (sbn.notification.category == Notification.CATEGORY_TRANSPORT) return true
        return NotificationText.hasMediaSession(sbn.notification.extras)
    }

    /** [ringtone] marks a channel with ringtone audio. Android does not mute it for Sonara. */
    private class ChannelInfo(val alert: ChannelAlert, val ringtone: Boolean = false,
                              val importance: Int = android.app.NotificationManager.IMPORTANCE_DEFAULT)

    /** How Android would alert for this notification. Unknown channels keep the Sonara sound. */
    private fun channelInfo(key: String): ChannelInfo = try {
        val ranking = Ranking()
        val channel = if (currentRanking.getRanking(key, ranking)) ranking.channel else null
        if (channel == null) ChannelInfo(ChannelAlert.SOUND)
        else {
            val alert = ChannelAlert.of(ranking.importance, channel.sound != null, channel.shouldVibrate())
            ChannelInfo(alert, alert == ChannelAlert.SOUND &&
                channel.audioAttributes?.usage == AudioAttributes.USAGE_NOTIFICATION_RINGTONE, ranking.importance)
        }
    } catch (_: RuntimeException) {
        ChannelInfo(ChannelAlert.SOUND)
    }

    private fun isBackground(sbn: StatusBarNotification, importance: Int): Boolean {
        val extras = sbn.notification.extras
        val ongoing = sbn.notification.flags and
            (Notification.FLAG_ONGOING_EVENT or Notification.FLAG_FOREGROUND_SERVICE) != 0
        val progress = extras.getInt(Notification.EXTRA_PROGRESS_MAX) > 0 ||
            extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE)
        return BackgroundNotice.matches(importance, ongoing, progress)
    }

    /** Android may suspend the CPU right after this callback, before the sound starts. */
    private fun holdCpu(): PowerManager.WakeLock? = try {
        getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "sonara:alert").apply { acquire(10_000) }
    } catch (_: RuntimeException) {
        null
    }

    private suspend fun explicitBlockRule(pkg: String): Boolean =
        RuleCache.appRule(this, pkg)?.action == Action.BLOCK

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val generation = LocalReset.generation
        if (generation % 2L != 0L) return
        val prefs = Prefs.get(this)
        val quiet = prefs.quietMode
        val hide = hidesNotifications(prefs)
        if (!prefs.enabled && !quiet) return
        if (sbn.packageName == packageName) return

        val started = SystemClock.elapsedRealtime()
        val title = titleOf(sbn)
        val text = textOf(sbn)
        val pkg = sbn.packageName
        if (com.sonara.app.logic.isSonaraQa(pkg)) return
        val key = sbn.key
        val clearable = sbn.isClearable
        val isSummary = (sbn.notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0
        // Respect the source app's request to alert only once
        // when progress or status changes.
        val onlyAlertOnce = (sbn.notification.flags and Notification.FLAG_ONLY_ALERT_ONCE) != 0
        pendingForgets.remove(key)?.cancel()

        val protected = isProtected(sbn)
        val alarm = isAlarm(sbn)
        val media = isMediaPlayback(sbn)
        // Read now: the ranking may change before the decision is ready.
        val channel = channelInfo(key)
        val background = !protected && !alarm && isBackground(sbn, channel.importance)
        val group = sbn.notification.group
        val groupAlert = sbn.notification.groupAlertBehavior
        val mutedSummary = GroupAlert.mutedSummary(group, isSummary, groupAlert)
        val channelAlert = if (GroupAlert.silent(group, isSummary, groupAlert)) ChannelAlert.NONE else channel.alert

        if (!protected && media) {
            if (!prefs.enabled || hide) return
            scope.launch {
                try {
                    if (explicitBlockRule(pkg)) {
                        try {
                            if (clearable) cancelNotification(key)
                            else {
                                snoozeNotification(key, SNOOZE_LONG_MS)
                                ourSnoozes.add(key)
                            }
                        } catch (_: Exception) {
                        }
                    }
                } catch (_: Exception) {
                }
            }
            return
        }

        // Compare here, because the coroutines below may finish in a different order.
        val content = contentOf(sbn)
        val prev = lastContent.put(key, Seen(content))
        // Skip repeated content, silent updates and empty group summaries.
        val fresh = prev?.content != content && !(onlyAlertOnce && prev != null && !prev.dismissed) &&
            !(isSummary && title.isBlank() && text.isBlank())
        val awake = if (fresh) holdCpu() else null

        scope.launch {
            // Before first unlock, Keystore may be inaccessible.
            // Handle Room failures so the listener can keep running.
            try {
                val decision = when {
                    protected -> Decision(Action.ALLOW, "Дзвінок або системна подія")
                    !prefs.enabled && quiet -> Decision(Action.SILENCE, appString(R.string.do_not_disturb))
                    else -> decideOrAllow(pkg, title, text, count = fresh)
                }

                if (generation != LocalReset.generation) return@launch
                val suppressForQuiet = DndMode.shouldSuppressNotification(hide, protected, alarm, media)
                if (suppressForQuiet || (prefs.enabled && decision.action == Action.BLOCK)) {
                    try {
                        if (clearable) cancelNotification(key)
                        else {
                            snoozeNotification(key, SNOOZE_LONG_MS)
                            ourSnoozes.add(key)
                        }
                    } catch (_: Exception) {
                    }
                }

                if (fresh) {
                    // Alert first, so the archive can store what really happened.
                    val outcome = if (prefs.enabled && decision.action == Action.ALLOW) {
                        try {
                            when {
                                // Android plays ringtone channels itself. A second sound would overlap.
                                channel.ringtone && silencing.value -> AlertOutcome.PHONE
                                quiet -> AlertOutcome.QUIET
                                Dnd.controlsSound(this@NotifierListener) -> Sounder.notifyAllowed(
                                    this@NotifierListener, pkg,
                                    // A rule set by the user outranks the channel settings of the app.
                                    when {
                                        mutedSummary -> ChannelAlert.NONE
                                        decision.explicit -> ChannelAlert.SOUND
                                        else -> channelAlert
                                    },
                                )
                                Dnd.isActive(this@NotifierListener) -> AlertOutcome.PHONE_DND
                                else -> AlertOutcome.PHONE
                            }
                        } catch (_: Exception) {
                            Diagnostics.record(Event.PROCESS_ERROR)
                            AlertOutcome.FAILED
                        }
                    } else null
                    try {
                        Db.get(this@NotifierListener).notifDao().insert(
                            NotifRecord(
                                pkg = pkg,
                                appLabel = appLabel(pkg),
                                title = title,
                                text = text,
                                postedAt = System.currentTimeMillis(),
                                verdict = decision.action,
                                verdictSource = decision.source,
                                outcome = outcome,
                                // A rule that makes it sound also makes it worth showing.
                                background = background && !(decision.explicit && decision.action == Action.ALLOW),
                            )
                        )
                    } catch (_: Exception) {
                        Diagnostics.record(Event.DATABASE_ERROR)
                    }
                    Diagnostics.record(Event.PROCESSED, SystemClock.elapsedRealtime() - started)
                    prune()
                }
            } catch (_: Exception) {
                Diagnostics.record(Event.PROCESS_ERROR)
            } finally {
                try { awake?.release() } catch (_: RuntimeException) {} // The timeout may have released it
            }
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification, rankingMap: RankingMap?, reason: Int) {
        val key = sbn.key
        // Android also reports a snooze as a removal. Forgetting it here would hide the notification for good.
        if (reason != REASON_SNOOZED) ourSnoozes.remove(key)
        if (reason in dismissals) lastContent.computeIfPresent(key) { _, seen -> seen.copy(dismissed = true) }
        // Keep content briefly to avoid replaying the same alert
        // during a cancel and repost cycle.
        pendingForgets.remove(key)?.cancel()
        pendingForgets[key] = scope.launch {
            kotlinx.coroutines.delay(20_000)
            lastContent.remove(key)
            pendingForgets.remove(key)
        }
    }

    private fun appLabel(pkg: String): String = labelCache.getOrPut(pkg) {
        try {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
        } catch (_: PackageManager.NameNotFoundException) {
            pkg
        }
    }
}
