package com.sonara.app.logic

import com.sonara.app.choose
import java.io.File
import java.time.Instant

/** Store only event codes, timestamps and durations. Call on the diagnostics worker. */
enum class Event(private val translated: () -> String) {
    CONNECT({ choose("Службу підключено", "Service connected") }), DISCONNECT({ choose("Службу відключено", "Service disconnected") }),
    PROCESSED({ choose("Оброблено сповіщення", "Notification processed") }), PLAY({ choose("Запущено звук", "Sound started") }),
    FALLBACK({ choose("Резервна мелодія", "Fallback sound") }), AUDIO_ERROR({ choose("Помилка програвача", "Player error") }),
    SOURCE_ERROR({ choose("Мелодія недоступна", "Sound unavailable") }), DATABASE_ERROR({ choose("Помилка архіву", "History error") }),
    PROCESS_ERROR({ choose("Помилка обробки", "Processing error") }), CHANNEL_ERROR({ choose("Помилка каналу", "Channel error") });

    val title: String get() = translated()
}

internal class EventJournal(private val dir: File, private val maxBytes: Long = 10_000_000) {
    private val segments = ArrayDeque<File>()
    private var bytes = 0L
    private val recent = ArrayDeque<String>()
    private val errors = ArrayDeque<String>()

    init {
        check(dir.isDirectory || dir.mkdirs())
        dir.listFiles().orEmpty().filter { it.extension == "log" }.sortedBy { it.name }.forEach {
            segments.addLast(it)
            bytes += it.length()
        }
    }

    fun load(now: Long) {
        prune(now)
        segments.forEach { file -> file.forEachLine { remember(it) } }
    }

    private fun remember(line: String) {
        // Power loss can leave a damaged line. One such line must not break the journal.
        val parts = line.split(" ")
        if (parts.size != 3 || parts[0].toLongOrNull() == null || Event.entries.none { it.name == parts[1] }) return
        val list = if ("_ERROR " in line) errors else recent
        if (list.size >= 20) list.removeFirst()
        list.addLast(line)
    }

    private fun prune(now: Long, extra: Long = 0) {
        val cutoff = now - 7 * 86_400_000L
        while (segments.isNotEmpty()) {
            val first = segments.first()
            if (first.nameWithoutExtension.toLong() > cutoff && bytes + extra <= maxBytes) break
            val length = first.length()
            check(first.delete() || !first.exists())
            bytes -= length
            segments.removeFirst()
        }
        for (list in listOf(errors, recent)) {
            while (list.isNotEmpty() && list.first().substringBefore(' ').toLong() <= cutoff) list.removeFirst()
        }
    }

    fun append(now: Long, event: Event, duration: Long) {
        val line = "$now ${event.name} $duration"
        val size = line.length + 1L
        prune(now, size)
        val last = segments.lastOrNull()
        val file = if (last == null || last.length() + size > 128000 ||
            now - last.nameWithoutExtension.toLong() >= 3600000) {
            File(dir, "$now.log").also { segments.addLast(it) }
        } else last
        file.appendText("$line\n")
        bytes += size
        remember(line)
    }

    fun tail(now: Long, onlyErrors: Boolean): List<String> {
        prune(now)
        return (if (onlyErrors) errors else recent).asReversed().map {
            val (time, code, ms) = it.split(" ")
            val stamp = Instant.ofEpochMilli(time.toLong()).atZone(java.time.ZoneId.systemDefault())
                .format(java.time.format.DateTimeFormatter.ofPattern("dd.MM HH:mm:ss"))
            "$stamp  ${Event.valueOf(code).title}" + if (ms != "-1") choose(" · $ms мс", " · $ms ms") else ""
        }
    }

    fun writeTo(out: java.io.OutputStream, now: Long) {
        prune(now)
        segments.forEach { it.inputStream().use { input -> input.copyTo(out) } }
    }

    fun clear() {
        segments.forEach { check(it.delete() || !it.exists()) }
        segments.clear()
        recent.clear()
        errors.clear()
        bytes = 0L
    }
}
