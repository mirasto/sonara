package com.sonara.legacy.ml

import com.sonara.legacy.data.Action
import com.sonara.legacy.data.NotifRecord

internal data class ResultCounts(
    val total: Int, val correct: Int, val review: Int, val missedAlerts: Int,
    val blocks: Int, val correctBlocks: Int,
)

internal data class Validation(
    val trained: Int,
    val overall: ResultCounts,
    val byApp: List<Pair<String, ResultCounts>>,
    val byLabel: Map<String, ResultCounts>,
)

/** Evaluate a private snapshot. Never replace the active model with the reduced training set. */
internal fun validate(records: List<NotifRecord>, policy: MlPolicy): Validation? {
    val examples = records.asSequence().filter { !it.isCall && it.userLabel != null }
        .sortedWith(compareByDescending<NotifRecord> { it.postedAt }.thenByDescending { it.id })
        .distinctBy { Triple(it.pkg, it.title, it.text) }.toList()
    if (examples.size < 5) return null
    val size = examples.size / 5
    val training = examples.drop(size)
    val candidate = PersonalModel.train(training)
    val results = examples.take(size).map { row ->
        row to candidate.predict(row.pkg, row.title, row.text, policy)
    }
    fun counts(rows: List<Pair<NotifRecord, Prediction>>) = ResultCounts(
        total = rows.size,
        correct = rows.count { (r, p) -> p.action == r.userLabel },
        review = rows.count { it.second.review },
        missedAlerts = rows.count { (r, p) -> r.userLabel == Action.ALLOW && p.action != Action.ALLOW },
        blocks = rows.count { it.second.action == Action.BLOCK },
        correctBlocks = rows.count { (r, p) -> p.action == Action.BLOCK && r.userLabel == Action.BLOCK },
    )
    return Validation(
        trained = training.size,
        overall = counts(results),
        byApp = results.groupBy { it.first.pkg }.values.sortedByDescending { it.size }.map {
            val example = it.first().first
            example.appLabel.ifBlank { example.pkg } to counts(it)
        },
        byLabel = results.groupBy { it.first.userLabel!! }.mapValues { counts(it.value) },
    )
}
