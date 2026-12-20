package com.sonara.legacy.service

import android.content.Context
import android.net.Uri
import android.os.Debug
import android.os.SystemClock
import com.sonara.legacy.data.Db
import com.sonara.legacy.data.Prefs
import com.sonara.legacy.logic.Event
import com.sonara.legacy.logic.EventJournal
import com.sonara.legacy.ml.Ml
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

    fun init(app: Context) {
        context = app.applicationContext
        scope.launch { runCatching { journal.load(System.currentTimeMillis()) } }
    }

    fun record(event: Event, ms: Long = -1) {
        val now = System.currentTimeMillis()
        scope.launch {
            runCatching {
                val edit = prefs.edit()
                fun increment(key: String, value: Long = 1) = edit.putLong(key, count(key) + value)
                if (event == Event.CONNECT) connectedAt = SystemClock.elapsedRealtime()
                if (event == Event.DISCONNECT) connectedAt = 0
                if (event == Event.PROCESSED) edit.putLong("last", now)
                increment(event.name)
                if (ms >= 0) increment(event.name + "_ms", ms)
                edit.apply()
                journal.append(now, event, ms)
            }
        }
    }

    private fun count(key: String) = prefs.getLong(key, 0)
    private fun average(event: Event): String {
        val n = count(event.name)
        return if (n == 0L) "—" else "%.1f мс".format(count(event.name + "_ms").toDouble() / n)
    }

    data class Snapshot(val values: Map<String, String>, val events: List<String>, val errors: List<String>)

    suspend fun snapshot(): Snapshot {
        val dbReady = runCatching { Db.get(context).ruleDao().appRule(context.packageName) }.isSuccess
        val sizes = withContext(Dispatchers.IO) {
            val db = context.databaseList().filter { it.startsWith("sonara_legacy") }.sumOf { context.getDatabasePath(it).length() }
            val audio = listOf("sounds", "app-sounds").sumOf { name ->
                File(context.filesDir, name).walk().filter { it.isFile }.sumOf { it.length() }
            }
            db to audio
        }
        return withContext(worker) {
            fun size(bytes: Long) = "%.2f МіБ".format(bytes / 1048576.0)
            fun state(ok: Boolean) = if (ok) "Так" else "Ні"
            val now = System.currentTimeMillis()
            val last = count("last")
            val uptime = if (connectedAt == 0L) 0L else (SystemClock.elapsedRealtime() - connectedAt) / 1000
            val values = linkedMapOf(
                "Служба підключена" to state(NotifierListener.connected),
                "Доступ до сповіщень" to state(androidx.core.app.NotificationManagerCompat
                    .getEnabledListenerPackages(context).contains(context.packageName)),
                "Не турбувати" to state(Dnd.isActive(context)),
                "Фільтрація активна" to state(Prefs.get(context).enabled && NotifierListener.connected),
                "Модель ML" to Ml.status(),
                "База доступна" to state(dbReady),
                "Пам’ять процесу (PSS)" to size(Debug.getPss() * 1024),
                "Поточне підключення" to "${uptime / 3600} год ${uptime / 60 % 60} хв ${uptime % 60} с",
                "Повторні підключення" to (count("CONNECT") - 1).coerceAtLeast(0).toString(),
                "Оброблено сповіщень" to count("PROCESSED").toString(),
                "Обробка в середньому" to average(Event.PROCESSED),
                "Запуск звуку в середньому" to average(Event.PLAY),
                "Помилки звуку" to count("AUDIO_ERROR").toString(),
                "Недоступні мелодії" to count("SOURCE_ERROR").toString(),
                "Резервна мелодія" to count("FALLBACK").toString(),
                "Останнє сповіщення" to if (last == 0L) "—" else DateFormat.getDateTimeInstance().format(Date(last)),
                "База та журнал бази" to size(sizes.first),
                "Аудіофайли" to size(sizes.second),
            )
            Snapshot(values, journal.tail(now, false), journal.tail(now, true))
        }
    }

    suspend fun export(uri: Uri, snapshot: Snapshot) = withContext(worker) {
        runCatching {
            requireNotNull(context.contentResolver.openOutputStream(uri, "wt")).buffered().use { out ->
                snapshot.values.forEach { (name, value) -> out.write("$name · $value\n".toByteArray()) }
                out.write("\nUnix_ms event duration_ms (-1 = без виміру)\n".toByteArray())
                journal.writeTo(out, System.currentTimeMillis())
            }
        }.isSuccess
    }

    suspend fun clear() = withContext(worker) {
        journal.clear()
        prefs.edit().clear().putLong("CONNECT", if (connectedAt == 0L) 0 else 1).apply()
    }
}
