package com.sonara.legacy.logic

import android.content.Context
import com.sonara.legacy.data.Action
import com.sonara.legacy.data.Db
import com.sonara.legacy.data.Prefs
import com.sonara.legacy.ml.Ml
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

data class Decision(val action: String, val source: String)

/**
 * Notification decision order
 * 1. Sender rule
 * 2. App rule
 * 3. Confident ML result if enabled globally or for this app
 * 4. Default action
 * Read from RuleCache and update hit counts in the background.
 */
class RuleEngine(context: Context) {
    private val appCtx = context.applicationContext
    private val prefs = Prefs.get(context)
    private val hitScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private fun hit(block: suspend () -> Unit) {
        hitScope.launch { try { block() } catch (_: Exception) {} }
    }

    suspend fun decide(pkg: String, title: String, text: String): Decision =
        evaluate(pkg, title, text, null)

    suspend fun preview(pkg: String, action: String): Decision =
        evaluate(pkg, "Тест Sonara", "Перевірка звуку та вібрації", action)

    private suspend fun evaluate(pkg: String, title: String, text: String, draft: String?): Decision {
        for (r in RuleCache.senderRulesNow(appCtx)) {
            if (r.pkg != null && r.pkg != pkg) continue
            val haystack = if (r.inText) "$title\n$text" else title
            if (r.pattern.isNotBlank() && haystack.contains(r.pattern, ignoreCase = true)) {
                if (draft == null) hit { Db.get(appCtx).ruleDao().incSenderHit(r.id) }
                return Decision(r.action, "Правило відправника «${r.pattern}»")
            }
        }

        val action = draft ?: RuleCache.appRule(appCtx, pkg)?.action ?: Action.DEFAULT
        val mlForced = action == Action.ML
        if (!mlForced && action != Action.DEFAULT) {
            if (draft == null) hit { Db.get(appCtx).ruleDao().incAppHit(pkg) }
            return Decision(action, "Правило застосунку")
        }

        if (prefs.mlEnabled || mlForced) {
            Ml.ensureLoaded(Db.get(appCtx))
            Ml.classify(pkg, title, text)?.let { (label, conf) ->
                if (conf >= prefs.mlThreshold) {
                    if (draft == null && mlForced) hit { Db.get(appCtx).ruleDao().incAppHit(pkg) }
                    return Decision(label, "ML (${(conf * 100).toInt()}%)")
                }
            }
        }

        return Decision(prefs.defaultAction, "Типова дія")
    }
}

/** Match digits with '*' as a wildcard. */
object CallMatcher {
    /** Normalize an eleven-digit domestic prefix of 8 to 7. */
    fun normalize(number: String): String {
        var d = number.filter { it.isDigit() }
        if (d.length == 11 && d.startsWith("8")) d = "7" + d.substring(1)
        return d
    }

    fun matches(pattern: String, number: String): Boolean {
        val raw = number.filter { it.isDigit() } // Keep the original domestic prefix
        val n = normalize(number)
        if (pattern.contains('*')) {
            val regex = Regex(pattern.split('*').joinToString(".*") {
                Regex.escape(it.filter { ch -> ch.isDigit() })
            })
            return regex.containsMatchIn(n) || regex.containsMatchIn(raw)
        }
        val p = normalize(pattern)
        if (p.isEmpty() || n.isEmpty()) return false
        // Compare the last 7 to 10 digits of full numbers
        // to tolerate differences in country codes and formatting.
        if (p.length >= 7 && n.length >= 7) {
            val k = minOf(p.length, n.length, 10)
            return p.takeLast(k) == n.takeLast(k)
        }
        // Match short patterns such as 8800 as substrings.
        return n.contains(p) || raw.contains(p)
    }
}
