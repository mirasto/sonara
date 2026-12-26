package com.sonara.app.service

import com.sonara.app.AppLanguage.string as appString
import com.sonara.app.R
import com.sonara.app.AppLanguage
import android.content.Context
import android.net.Uri
import android.os.Debug
import android.os.SystemClock
import com.sonara.app.data.Db
import com.sonara.app.data.Prefs
import com.sonara.app.logic.Event
import com.sonara.app.logic.EventJournal
import com.sonara.app.ml.Ml
import java.io.File
import java.text.DateFormat
import java.util.Date
import java.util.concurrent.Executors
import kotlinx.coroutines.*

object Diagnostics {
    private val worker = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + worker)
    private lateinit var context: Context
    private val prefs by lazy { context.getSharedPreferences("diagnostics", Context.MODE_PRIVATE) }
    private val journal by lazy { EventJournal(File(context.noBackupFilesDir, "diagnostics")) }
    private var connectedAt = 0L

    // Written together, so a notification does not cause several disk writes. Used on the worker only.
    private class Entry(val time: Long, val event: Event, val ms: Long)
    private val waiting = mutableListOf<Entry>()
    private var flushing: Job? = null
    private const val FLUSH_MS = 60_000L

    private fun flush() {
        flushing?.cancel()
        flushing = null
        if (waiting.isEmpty()) return
        val entries = waiting.toList()
        waiting.clear()
        val added = mutableMapOf<String, Long>()
        for (entry in entries) {
            added.merge(entry.event.name, 1, Long::plus)
            if (entry.ms >= 0) added.merge(entry.event.name + "_ms", entry.ms, Long::plus)
        }
        val edit = prefs.edit()
        added.forEach { (key, value) -> edit.putLong(key, count(key) + value) }
        entries.lastOrNull { it.event == Event.PROCESSED }?.let { edit.putLong("last", it.time) }
        edit.apply()
        for (entry in entries) journal.append(entry.time, entry.event, entry.ms)
    }

    fun init(app: Context) {
        context = app.applicationContext
        scope.launch { runCatching { journal.load(System.currentTimeMillis()) } }
    }

    fun record(event: Event, ms: Long = -1) {
        val now = System.currentTimeMillis()
        scope.launch {
            runCatching {
                if (!Prefs.get(context).diagnosticsEnabled) {
                    // Keep the connection time correct for the status shown on screen.
                    if (event == Event.CONNECT) connectedAt = SystemClock.elapsedRealtime()
                    if (event == Event.DISCONNECT) connectedAt = 0
                    return@launch
                }
                if (event == Event.CONNECT) connectedAt = SystemClock.elapsedRealtime()
                if (event == Event.DISCONNECT) connectedAt = 0
                waiting.add(Entry(now, event, ms))
                // Errors and connection changes often come right before the process stops.
                if (event != Event.PROCESSED && event != Event.PLAY || waiting.size >= 100) flush()
                else if (flushing == null) flushing = scope.launch {
                    delay(FLUSH_MS)
                    flushing = null
                    runCatching { flush() }
                }
            }
        }
    }

    private fun count(key: String) = prefs.getLong(key, 0)
    private fun average(event: Event): String {
        val n = count(event.name)
        return if (n == 0L) "—" else appString(R.string.milliseconds_format).format(count(event.name + "_ms").toDouble() / n)
    }

    data class Snapshot(val values: Map<String, String>, val events: List<String>, val errors: List<String>)

    suspend fun snapshot(): Snapshot {
        val dbReady = runCatching { Db.get(context).ruleDao().appRule(context.packageName) }.isSuccess
        val sizes = withContext(Dispatchers.IO) {
            val db = context.databaseList().filter { it.startsWith("sonara") }.sumOf { context.getDatabasePath(it).length() }
            val audio = listOf("sounds", "app-sounds").sumOf { name ->
                File(context.filesDir, name).walk().filter { it.isFile }.sumOf { it.length() }
            }
            db to audio
        }
        return withContext(worker) {
            runCatching { flush() }
            fun size(bytes: Long) = appString(R.string.memory_format).format(bytes / 1048576.0)
            fun state(ok: Boolean) = if (ok) appString(R.string.yes) else appString(R.string.no)
            val now = System.currentTimeMillis()
            val last = count("last")
            val uptime = if (connectedAt == 0L) 0L else (SystemClock.elapsedRealtime() - connectedAt) / 1000
            val values = linkedMapOf(
                appString(R.string.service_connected) to state(NotifierListener.connected),
                appString(R.string.notification_access) to state(androidx.core.app.NotificationManagerCompat
                    .getEnabledListenerPackages(context).contains(context.packageName)),
                appString(R.string.do_not_disturb) to state(Dnd.isActive(context) || Prefs.get(context).quietMode),
                appString(R.string.original_sounds_muted) to state(NotifierListener.silencing.value),
                appString(R.string.filtering_active) to state(Prefs.get(context).enabled && NotifierListener.connected),
                appString(R.string.ml_model) to Ml.status(),
                appString(R.string.database_available) to state(dbReady),
                appString(R.string.database_encrypted) to state(Prefs.get(context).dbEncrypted),
                appString(R.string.process_memory_pss) to size(Debug.getPss() * 1024),
                appString(R.string.connected_for) to appString(R.string.connection_duration, uptime / 3600, uptime / 60 % 60, uptime % 60),
                appString(R.string.reconnections) to (count("CONNECT") - 1).coerceAtLeast(0).toString(),
                appString(R.string.notifications_processed) to count("PROCESSED").toString(),
                appString(R.string.average_processing_time) to average(Event.PROCESSED),
                appString(R.string.average_sound_startup_time) to average(Event.PLAY),
                appString(R.string.sound_errors) to count("AUDIO_ERROR").toString(),
                appString(R.string.unavailable_sounds) to count("SOURCE_ERROR").toString(),
                appString(R.string.fallback_sound) to count("FALLBACK").toString(),
                appString(R.string.last_notification) to if (last == 0L) "—" else DateFormat.getDateTimeInstance(DateFormat.DEFAULT, DateFormat.DEFAULT, AppLanguage.locale).format(Date(last)),
                appString(R.string.database_and_journal) to size(sizes.first),
                appString(R.string.audio_files) to size(sizes.second),
            )
            Snapshot(values, journal.tail(now, false), journal.tail(now, true))
        }
    }

    suspend fun export(uri: Uri, snapshot: Snapshot) = withContext(worker) {
        runCatching {
            flush()
            requireNotNull(context.contentResolver.openOutputStream(uri, "wt")).buffered().use { out ->
                snapshot.values.forEach { (name, value) -> out.write("$name · $value\n".toByteArray()) }
                out.write(appString(R.string.report_header).toByteArray())
                journal.writeTo(out, System.currentTimeMillis())
            }
        }.isSuccess
    }

    suspend fun clear() = withContext(worker) {
        waiting.clear()
        journal.clear()
        prefs.edit().clear().putLong("CONNECT", if (connectedAt == 0L) 0 else 1).apply()
    }
}
