package com.sonara.app.ml

import com.sonara.app.choose
import androidx.room.withTransaction
import com.sonara.app.data.BayesToken
import com.sonara.app.data.Db
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlin.math.exp
import kotlin.math.ln

/**
 * Multinomial Naive Bayes calculations with no Android or Room dependency.
 * Covered by unit tests.
 */
class BayesCore private constructor(
    private val docCount: Map<String, Int>,
    private val tokenCount: Map<String, Map<String, Int>>,
    private val totalTokens: Map<String, Int>,
    private val vocabSize: Int,
) {
    companion object {
        const val DOC = "__doc__"

        fun fromRows(rows: List<BayesToken>): BayesCore? {
            if (rows.isEmpty()) return null
            val docCount = HashMap<String, Int>()
            val tokenCount = HashMap<String, HashMap<String, Int>>()
            val vocab = HashSet<String>()
            for (r in rows) {
                if (r.token == DOC) docCount[r.label] = r.count
                else {
                    tokenCount.getOrPut(r.label) { HashMap() }[r.token] = r.count
                    vocab.add(r.token)
                }
            }
            if (docCount.isEmpty()) return null
            val totals = tokenCount.mapValues { (_, m) -> m.values.sum() }
            return BayesCore(docCount, tokenCount, totals, vocab.size.coerceAtLeast(1))
        }

    }

    val documents = docCount.values.sum()
    private val vocabularySet = tokenCount.values.flatMapTo(hashSetOf()) { it.keys }
    fun knows(word: String) = word in vocabularySet
    fun likelihood(word: String, label: String) =
        ((tokenCount[label]?.get(word) ?: 0) + 1.0) / ((totalTokens[label] ?: 0) + vocabSize)

    val classes: Set<String> get() = docCount.keys
    val vocabulary: Int get() = vocabSize
    fun docs(label: String): Int = docCount[label] ?: 0

    /** Return the label and confidence or null for fewer than two classes. */
    fun classify(tokens: List<String>): Pair<String, Double>? {
        if (docCount.size < 2) return null
        val best = probabilities(tokens).maxBy { it.value }
        return best.key to best.value
    }

    fun probabilities(tokens: List<String>): Map<String, Double> {
        val logScores = docCount.mapValues { (label, docs) ->
            ln(docs / documents.toDouble()) + tokens.sumOf { ln(likelihood(it, label)) }
        }
        val max = logScores.values.max()
        val expScores = logScores.mapValues { exp(it.value - max) }
        val sum = expScores.values.sum()
        return expScores.mapValues { it.value / sum }
    }
}

object Ml {
    @Volatile private var model: PersonalModel? = null
    private val trainScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // Recreate derived templates from existing labels, including after a 1.1 upgrade.
    // Room serializes this snapshot with manual rebuilds and backup restores.
    suspend fun ensureLoaded(db: Db) {
        if (model != null) return
        db.withTransaction {
            if (model == null) {
                val rows = db.notifDao().labeled()
                model = if (rows.isEmpty()) PersonalModel.cached(db.bayesDao().all())
                    else PersonalModel.train(rows)
            }
        }
    }

    suspend fun rebuild(db: Db): Int = db.withTransaction {
        val rows = db.notifDao().labeled()
        var counts = emptyList<BayesToken>()
        val next = PersonalModel.train(rows) { counts = it }
        db.bayesDao().clear()
        if (counts.isNotEmpty()) db.bayesDao().insertAll(counts)
        model = next
        rows.size
    }

    suspend fun resetTraining(db: Db) = db.withTransaction {
        db.notifDao().clearTrainingLabels()
        db.bayesDao().clear()
        model = PersonalModel.cached(emptyList())
    }

    /** Retraining continues after the initiating screen closes. */
    fun rebuildAsync(db: Db) {
        trainScope.launch { try { rebuild(db) } catch (_: Exception) {} }
    }

    internal fun predict(pkg: String, title: String, text: String, policy: MlPolicy) =
        checkNotNull(model).predict(pkg, title, text, policy)

    fun status() = when {
        model == null -> choose("Не завантажено", "Not loaded")
        model?.global == null -> choose("Не навчено", "Not trained")
        else -> choose("Завантажено", "Loaded")
    }

    fun stats(): String {
        val m = model?.global ?: return choose("модель ще не навчено", "model not trained yet")
        val docs = m.classes.joinToString(", ") { "${actionLabel(it)}: ${m.docs(it)}" }
        return choose("вибірка [$docs], словник: ${m.vocabulary}", "samples [$docs], vocabulary · ${m.vocabulary}")
    }

    private fun actionLabel(a: String) = when (a) {
        "ALLOW" -> choose("звук", "sound"); "SILENCE" -> choose("тихо", "quiet"); "BLOCK" -> choose("блок", "block"); else -> a
    }
}
