package com.sonara.legacy.logic

import com.sonara.legacy.data.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import com.sonara.legacy.ml.MessageFeatures
import java.time.ZonedDateTime

internal fun isSonaraQa(pkg: String) =
    pkg.startsWith("com.sonara.legacy.qa") && pkg.removePrefix("com.sonara.legacy.qa")
        .removeSuffix(".test").all { it.isDigit() }

internal enum class MutePeriod(val title: String, private val minutes: Long) {
    SHORT("15 хв", 15), HOUR("1 год", 60), EIGHT("8 год", 480), MORNING("До 08:00", 0);

    fun until(now: ZonedDateTime): Long {
        val morning = now.withHour(8).withMinute(0).withSecond(0).withNano(0)
        val end = when {
            minutes > 0 -> now.plusMinutes(minutes)
            now < morning -> morning
            else -> morning.plusDays(1)
        }
        return end.toInstant().toEpochMilli()
    }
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
    val key = MessageFeatures.parse(title, text).key
    return if (key == null) ReviewKey(pkg, null, title, text) else ReviewKey(pkg, key, "", "")
}

internal enum class LearningState(val title: String) {
    EMPTY("Немає прикладів"), LEARNING("Навчається"), CONFIDENT("Впевнено розпізнає")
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
    val labels = mutableMapOf<ReviewKey, String>()
    val conflicts = mutableSetOf<ReviewKey>()
    for (r in labeled) {
        val label = r.userLabel ?: continue
        if (r.isCall || isSonaraQa(r.pkg)) continue
        val key = r.reviewKey()
        val previous = labels.put(key, label)
        if (previous != null && previous != label) conflicts.add(key)
    }
    val groups = pending.asSequence().filter {
        it.userLabel == null && !it.isCall && it.verdictSource.startsWith("ML?") &&
            it.pkg !in fixedApps && !isSonaraQa(it.pkg) && rules.winner(it.pkg, it.title, it.text) == null
    }.groupBy { it.reviewKey() }.filterKeys { it !in labels || it in conflicts }.values.toList()
    return LearningSnapshot(groups, labels.keys.groupingBy { it.pkg }.eachCount(), conflicts.mapTo(mutableSetOf()) { it.pkg })
}

internal fun learningFlow(db: Db) = combine(
    db.notifDao().pendingReview().distinctUntilChanged(),
    db.notifDao().trainingExamples().distinctUntilChanged(),
    db.ruleDao().appRules().map { rows ->
        rows.filter { it.action != Action.ML && it.action != Action.DEFAULT }.mapTo(mutableSetOf()) { it.pkg }
    }.distinctUntilChanged(),
    db.ruleDao().senderRules().map { rows -> rows.map { it.copy(hits = 0) } }.distinctUntilChanged().map(::RuleSet)
) { pending, labeled, fixedApps, rules ->
    learningSnapshot(pending, labeled, fixedApps, rules)
}.flowOn(Dispatchers.Default)

private data class RepeatKey(
    val day: java.time.LocalDate, val pkg: String, val title: String, val text: String,
    val verdict: String, val label: String?, val callId: Long?
)

internal fun groupRepeats(rows: List<NotifRecord>): List<List<NotifRecord>> {
    val zone = java.time.ZoneId.systemDefault()
    return rows.groupBy { row ->
        val date = java.time.Instant.ofEpochMilli(row.postedAt).atZone(zone).toLocalDate()
        RepeatKey(date, row.pkg, row.title, row.text, row.verdict, row.userLabel, row.id.takeIf { row.isCall })
    }.values.toList()
}
