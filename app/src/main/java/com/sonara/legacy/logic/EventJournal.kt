package com.sonara.legacy.logic

import java.io.File
import java.time.Instant

/** Store only event codes, timestamps and durations. Call on the diagnostics worker. */
enum class Event(val title: String) {
    CONNECT("Службу підключено"), DISCONNECT("Службу відключено"),
    PROCESSED("Оброблено сповіщення"), PLAY("Запущено звук"),
    FALLBACK("Резервна мелодія"), AUDIO_ERROR("Помилка програвача"),
    SOURCE_ERROR("Мелодія недоступна"), DATABASE_ERROR("Помилка архіву"),
    PROCESS_ERROR("Помилка обробки"), CHANNEL_ERROR("Помилка каналу")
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
            "$stamp  ${Event.valueOf(code).title}" + if (ms != "-1") " · $ms мс" else ""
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
