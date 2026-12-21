package com.sonara.legacy.ml

import com.sonara.legacy.data.Action
import com.sonara.legacy.data.BayesToken
import com.sonara.legacy.data.NotifRecord
import kotlin.math.ln

data class MlPolicy(
    val allow: Float = .70f,
    val quiet: Float = .85f,
    val block: Float = .95f,
) {
    fun threshold(action: String) = when (action) {
        Action.ALLOW -> allow
        Action.SILENCE -> quiet
        else -> block
    }
}

internal data class Prediction(
    val action: String,
    val reason: String,
    val review: Boolean = false,
    val score: Double? = null,
    val matches: Int = 0,
    val evidence: List<String> = emptyList(),
    val threshold: Float? = null,
) {
    fun describe() = buildString {
        append(if (review) "ML? · " else "ML · ")
        append(reason)
        score?.let { append(" · оцінка ${(it * 100).toInt()}%") }
        threshold?.let { append(" · поріг ${(it * 100).toInt()}%") }
        if (matches > 0) append(" · збігів шаблону $matches")
        if (review) append("\nML не впевнений. Залишено зі звуком.")
        if (evidence.isNotEmpty()) append("\nОзнаки · ${evidence.joinToString(", ")}")
    }
}

private class Counts {
    private val counts = mutableMapOf<String, MutableMap<String, Int>>()
    private val docs = mutableMapOf<String, Int>()

    fun add(label: String, words: List<String>) {
        docs[label] = (docs[label] ?: 0) + 1
        val bag = counts.getOrPut(label) { hashMapOf() }
        for (word in words) bag[word] = (bag[word] ?: 0) + 1
    }

    fun rows() = buildList {
        for ((label, size) in docs) add(BayesToken(BayesCore.DOC, label, size))
        for ((label, bag) in counts) for ((word, n) in bag) add(BayesToken(word, label, n))
    }
}

internal class PersonalModel private constructor(
    val global: BayesCore?,
    private val local: Map<String, BayesCore>,
    private val templates: Map<Pair<String, String>, Map<String, Int>>,
) {
    companion object {
        fun train(records: List<NotifRecord>, save: (List<BayesToken>) -> Unit = {}): PersonalModel {
            val all = Counts()
            val groups = mutableMapOf<String, Counts>()
            val templates = mutableMapOf<Pair<String, String>, MutableMap<String, Int>>()
            for (r in records) {
                val label = r.userLabel ?: continue
                if (r.isCall) continue
                val message = MessageFeatures.parse(r.title, r.text)
                all.add(label, message.words + "pkg:${r.pkg}")
                groups.getOrPut(r.pkg) { Counts() }.add(label, message.words)
                message.key?.let { key ->
                    val votes = templates.getOrPut(r.pkg to key) { mutableMapOf() }
                    votes[label] = (votes[label] ?: 0) + 1
                }
            }
            val rows = all.rows()
            save(rows)
            return PersonalModel(BayesCore.fromRows(rows), groups.mapValues {
                checkNotNull(BayesCore.fromRows(it.value.rows()))
            }, templates)
        }

        fun cached(rows: List<BayesToken>) = PersonalModel(BayesCore.fromRows(rows), emptyMap(), emptyMap())
    }

    fun predict(pkg: String, title: String, text: String, policy: MlPolicy): Prediction {
        val message = MessageFeatures.parse(title, text)
        val votes = message.key?.let { templates[pkg to it] }.orEmpty()
        val matches = votes.values.sum()
        if (votes.size > 1) return Prediction(Action.ALLOW, "Суперечливі мітки", true, matches = matches)
        if (votes.size == 1) return Prediction(votes.keys.single(), "Шаблон цього застосунку", matches = matches)

        val model = global
        if (model == null || model.classes.size < 2) return Prediction(Action.ALLOW, "Замало міток", true)
        val known = message.words.distinct().filter { model.knows(it) }
        val informative = known.filter { !it.startsWith('@') }
        if (informative.isEmpty()) return Prediction(Action.ALLOW, "Незнайомий текст", true)
        val app = local[pkg]?.takeIf { it.classes.size >= 2 && informative.any(it::knows) }
        val packageWord = "pkg:$pkg"
        val shared = model.probabilities(known + listOfNotNull(packageWord.takeIf(model::knows)))
        val personal = app?.probabilities(known.filter(app::knows)).orEmpty()
        val weight = if (app == null) 0.0 else (app.documents / (app.documents + 4.0)).coerceAtMost(.85)
        val scores = shared.mapValues { (label, p) -> (1 - weight) * p + weight * (personal[label] ?: 0.0) }
        val (winner, score) = scores.maxBy { it.value }
        val runnerUp = scores.filterKeys { it != winner }.maxBy { it.value }.key
        fun influence(word: String): Double {
            fun BayesCore.delta() = ln(likelihood(word, winner) / likelihood(word, runnerUp))
            return (1 - weight) * model.delta() + weight * (app?.takeIf { it.knows(word) }?.delta() ?: 0.0)
        }
        val evidence = informative.filter { influence(it) > 0.0 }.sortedByDescending(::influence).take(3)
        val origin = if (app == null) "Спільна модель" else "Модель застосунку та спільна"
        val enough = score >= policy.threshold(winner) && evidence.isNotEmpty() &&
            (winner == Action.ALLOW || evidence.size >= 2)
        if (enough) return Prediction(winner, origin, score = score, evidence = evidence, threshold = policy.threshold(winner))
        val candidate = when (winner) {
            Action.ALLOW -> "звук"
            Action.SILENCE -> "тихо"
            else -> "блокування"
        }
        val why = if (score < policy.threshold(winner)) "поріг ${(policy.threshold(winner) * 100).toInt()}%"
            else "замало ознак"
        return Prediction(Action.ALLOW, "$origin · прогноз $candidate, $why", true, score, evidence = evidence)
    }
}
