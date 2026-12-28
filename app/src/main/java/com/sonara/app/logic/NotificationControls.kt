package com.sonara.app.logic

import com.sonara.app.choose
import com.sonara.app.data.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import com.sonara.app.ml.MessageFeatures
import java.time.ZonedDateTime

internal fun isSonaraQa(pkg: String) =
    pkg.startsWith("com.sonara.app.qa") && pkg.removePrefix("com.sonara.app.qa")
        .removeSuffix(".test").all { it.isDigit() }

internal enum class MutePeriod(private val translated: () -> String, private val minutes: Long) {
    SHORT({ choose("15 хв", "15 min") }, 15), HOUR({ choose("1 год", "1 hour") }, 60), EIGHT({ choose("8 год", "8 hours") }, 480), MORNING({ choose("До 08:00", "Until 08:00") }, 0);

    fun until(now: ZonedDateTime): Long {
        val morning = now.withHour(8).withMinute(0).withSecond(0).withNano(0)
        val end = when {
            minutes > 0 -> now.plusMinutes(minutes)
            now < morning -> morning
            else -> morning.plusDays(1)
        }
        return end.toInstant().toEpochMilli()
    }

    val title: String get() = translated()
}

internal class AlertGate(private val intervalMs: Long = 5000L) {
    private val last = mutableMapOf<String, Long>()

    @Synchronized fun accept(pkg: String, now: Long): Boolean {
        last.entries.removeAll { now - it.value >= intervalMs }
        if (pkg in last) return false
        last[pkg] = now
        return true
    }
}

private data class ReviewKey(val pkg: String, val template: String?, val title: String, val text: String)

private fun NotifRecord.reviewKey(): ReviewKey {
    val key = MessageFeatures.parse(title, text, includeWords = false).key
    return if (key == null) ReviewKey(pkg, null, title, text) else ReviewKey(pkg, key, "", "")
}

// Within one snapshot, adjacent notifications often differ only in numeric fields.
// The parser uses digit positions and lengths, except in literal words such as "2fa".
private fun sameNumericTemplate(a: String, b: String): Boolean {
    if (a.length != b.length) return false
    for (i in a.indices) {
        if (a[i] == b[i]) continue
        if (a[i] !in '0'..'9' || b[i] !in '0'..'9') return false
        if (i + 1 < a.length && a[i + 1].isLetter()) return false
    }
    return true
}

internal enum class LearningState(private val translated: () -> String) {
    EMPTY({ choose("Немає прикладів", "No examples") }), LEARNING({ choose("Навчається", "Learning") }), CONFIDENT({ choose("Впевнено розпізнає", "Recognizes patterns") });

    val title: String get() = translated()
}

internal data class LearningSnapshot(
    val groups: List<List<NotifRecord>>,
    val examples: Map<String, Int>,
    val conflicts: Set<String>
) {
    val pending = groups.mapTo(mutableSetOf()) { it.first().pkg }

    fun state(pkg: String, confident: Int): LearningState = when {
        pkg !in examples -> LearningState.EMPTY
        examples.getValue(pkg) < 3 || pkg in conflicts || pkg in pending || confident < 5 -> LearningState.LEARNING
        else -> LearningState.CONFIDENT
    }
}

internal fun learningSnapshot(
    pending: List<NotifRecord>, labeled: List<NotifRecord>,
    fixedApps: Set<String> = emptySet(), rules: RuleSet = RuleSet(emptyList())
): LearningSnapshot {
    var previousRow: NotifRecord? = null
    var previousKey: ReviewKey? = null
    fun keyFor(row: NotifRecord): ReviewKey {
        val last = previousRow
        val key = previousKey
        if (last != null && key?.template != null && row.pkg == last.pkg &&
            row.title == last.title && sameNumericTemplate(row.text, last.text)) return key
        previousRow = row
        return row.reviewKey().also { previousKey = it }
    }

    val labels = mutableMapOf<ReviewKey, String>()
    val conflicts = mutableSetOf<ReviewKey>()
    for (r in labeled) {
        val label = r.userLabel ?: continue
        if (r.isCall || isSonaraQa(r.pkg)) continue
        val key = keyFor(r)
        val previous = labels.put(key, label)
        if (previous != null && previous != label) conflicts.add(key)
    }
    val groups = pending.asSequence().filter {
        it.userLabel == null && !it.isCall && it.verdictSource.startsWith("ML?") &&
            it.pkg !in fixedApps && !isSonaraQa(it.pkg) && rules.winner(it.pkg, it.title, it.text) == null
    }.groupBy(::keyFor).filterKeys { it !in labels || it in conflicts }.values.toList()
    return LearningSnapshot(groups, labels.keys.groupingBy { it.pkg }.eachCount(), conflicts.mapTo(mutableSetOf()) { it.pkg })
}

/** [background] also includes the notifications that Android keeps out of sight. */
internal fun learningFlow(db: Db, background: Boolean) = combine(
    db.notifDao().pendingReview().map { rows -> if (background) rows else rows.filter { !it.background } }.distinctUntilChanged(),
    db.notifDao().trainingExamples().distinctUntilChanged(),
    db.ruleDao().appRules().map { rows ->
        rows.filter { it.action != Action.ML && it.action != Action.DEFAULT }.mapTo(mutableSetOf()) { it.pkg }
    }.distinctUntilChanged(),
    db.matchingRules().map(::RuleSet)
) { pending, labeled, fixedApps, rules ->
    learningSnapshot(pending, labeled, fixedApps, rules)
}.flowOn(Dispatchers.Default)

private data class RepeatKey(
    val day: java.time.LocalDate, val pkg: String, val title: String, val text: String,
    val verdict: String, val label: String?, val callId: Long?
)

/** Put the rows of one day together by app, in the order of the newest row. Calls stay separate. */
internal fun groupByApp(rows: List<NotifRecord>): List<List<NotifRecord>> =
    rows.groupBy<NotifRecord, Any> { if (it.isCall) it.id else it.pkg }.values.toList()

internal fun groupRepeats(rows: List<NotifRecord>): List<List<NotifRecord>> {
    val zone = java.time.ZoneId.systemDefault()
    return rows.groupBy { row ->
        val date = java.time.Instant.ofEpochMilli(row.postedAt).atZone(zone).toLocalDate()
        RepeatKey(date, row.pkg, row.title, row.text, row.verdict, row.userLabel, row.id.takeIf { row.isCall })
    }.values.toList()
}
