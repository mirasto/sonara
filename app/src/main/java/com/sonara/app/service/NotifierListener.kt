package com.sonara.app.service

import com.sonara.app.logic.LocalReset

import android.app.Notification
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.telephony.TelephonyManager
import com.sonara.app.data.Action
import com.sonara.app.data.Db
import com.sonara.app.data.NotifRecord
import com.sonara.app.data.Prefs
import com.sonara.app.logic.AlertOutcome
import com.sonara.app.logic.ChannelAlert
import com.sonara.app.logic.Decision
import com.sonara.app.logic.DndMode
import com.sonara.app.logic.RuleCache
import com.sonara.app.logic.RuleEngine
import com.sonara.app.AppLanguage.string as appString
import com.sonara.app.R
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
    private val lastContent = ConcurrentHashMap<String, String>()
    private val labelCache = ConcurrentHashMap<String, String>()
    // Track only notifications snoozed by this service so we can restore them.
    private val ourSnoozes = ConcurrentHashMap.newKeySet<String>()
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
        runWithDatabase {
            val db = Db.get(this@NotifierListener)
            Ml.ensureLoaded(db)
            val days = Prefs.get(this@NotifierListener).autoPruneDays
            if (days > 0) {
                try {
                    db.notifDao().pruneUnlabeled(System.currentTimeMillis() - days * 24L * 60 * 60 * 1000)
                } catch (_: Exception) {
                }
            }
        }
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

    private suspend fun decideFor(sbn: StatusBarNotification): Decision {
        val extras = sbn.notification.extras
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.takeIf { it.isNotBlank() }
            ?: extras.getCharSequence(Notification.EXTRA_TEXT))?.toString().orEmpty()
        return engine.decide(sbn.packageName, title, text)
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
        return sbn.notification.extras.containsKey(Notification.EXTRA_MEDIA_SESSION)
    }

    /** How Android would alert for this notification. Unknown channels keep the Sonara sound. */
    private fun channelAlert(key: String): ChannelAlert = try {
        val ranking = Ranking()
        val channel = if (currentRanking.getRanking(key, ranking)) ranking.channel else null
        if (channel == null) ChannelAlert.SOUND
        else ChannelAlert.of(ranking.importance, channel.sound != null, channel.shouldVibrate())
    } catch (_: RuntimeException) {
        ChannelAlert.SOUND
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
        val extras = sbn.notification.extras
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.takeIf { it.isNotBlank() }
            ?: extras.getCharSequence(Notification.EXTRA_TEXT))?.toString().orEmpty()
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
        val channelAlert = channelAlert(key)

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

        scope.launch {
            // Before first unlock, Keystore may be inaccessible.
            // Handle Room failures so the listener can keep running.
            try {
                val decision = when {
                    protected -> Decision(Action.ALLOW, "Дзвінок або системна подія")
                    !prefs.enabled && quiet -> Decision(Action.SILENCE, appString(R.string.do_not_disturb))
                    else -> engine.decide(pkg, title, text)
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

                // Skip repeated content, silent updates
                // and empty group summaries in the archive.
                val content = "$pkg|$title|$text"
                val prev = lastContent.put(key, content)
                val isDuplicate = prev == content
                val silentUpdate = onlyAlertOnce && prev != null
                if (!isDuplicate && !silentUpdate && !(isSummary && title.isBlank() && text.isBlank())) {
                    // Alert first, so the archive can store what really happened.
                    val outcome = if (prefs.enabled && decision.action == Action.ALLOW && !protected) {
                        try {
                            when {
                                quiet -> AlertOutcome.QUIET
                                Dnd.controlsSound(this@NotifierListener) -> Sounder.notifyAllowed(
                                    this@NotifierListener, pkg,
                                    // A rule set by the user outranks the channel settings of the app.
                                    if (decision.explicit) ChannelAlert.SOUND else channelAlert,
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
                            )
                        )
                    } catch (_: Exception) {
                        Diagnostics.record(Event.DATABASE_ERROR)
                    }
                    Diagnostics.record(Event.PROCESSED, SystemClock.elapsedRealtime() - started)
                }
            } catch (_: Exception) {
                Diagnostics.record(Event.PROCESS_ERROR)
            }
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        val key = sbn.key
        ourSnoozes.remove(key)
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
