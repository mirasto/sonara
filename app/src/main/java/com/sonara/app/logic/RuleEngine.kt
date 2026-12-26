package com.sonara.app.logic

import com.sonara.app.choose
import android.content.Context
import com.sonara.app.data.Action
import com.sonara.app.data.Db
import com.sonara.app.data.Prefs
import com.sonara.app.ml.Ml
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** [explicit] marks a rule set by the user, as opposed to a prediction or the default action. */
data class Decision(val action: String, val source: String, val explicit: Boolean = false)

/**
 * Notification decision order
 * 1. Content, then sender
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

    /** [count] adds a hit to the matching rule. Leave it off for updates of the same notification. */
    suspend fun decide(pkg: String, title: String, text: String, count: Boolean = true): Decision =
        evaluate(pkg, title, text, null, count)

    suspend fun preview(pkg: String, action: String): Decision =
        evaluate(pkg, "Тест Sonara", "Перевірка звуку та вібрації", action, count = false)

    private suspend fun evaluate(pkg: String, title: String, text: String, draft: String?, count: Boolean): Decision {
        RuleCache.senderRulesNow(appCtx).winner(pkg, title, text)?.let { r ->
            if (count) hit { Db.get(appCtx).ruleDao().incSenderHit(r.id) }
            return Decision(r.action, r.explanation(), explicit = true)
        }

        val action = draft ?: RuleCache.appRule(appCtx, pkg)?.action ?: Action.DEFAULT
        val mlForced = action == Action.ML
        if (!mlForced && action != Action.DEFAULT) {
            if (count) hit { Db.get(appCtx).ruleDao().incAppHit(pkg) }
            return Decision(action, choose("Правило застосунку", "App rule"), explicit = true)
        }

        Ml.ensureLoaded(Db.get(appCtx))
        val prediction = Ml.predict(pkg, title, text, prefs.mlPolicy())
        if (count && mlForced) hit { Db.get(appCtx).ruleDao().incAppHit(pkg) }
        return Decision(prediction.action, prediction.describe())
    }
}

/** Match digits with '*' as a wildcard. */
object CallMatcher {
    /** Shorter patterns match anywhere in a number. */
    const val FULL_NUMBER_DIGITS = 7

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
            if (n.isEmpty() || pattern.length > 64 || pattern.none { it.isDigit() }) return false
            val parts = pattern.filter { it.isDigit() || it == '*' }.split('*')
            fun match(value: String): Boolean {
                val end = value.length - parts.last().length
                if (parts.first().length > end || !value.startsWith(parts.first()) || !value.endsWith(parts.last())) return false
                var offset = parts.first().length
                for (part in parts.drop(1).dropLast(1)) {
                    val index = value.indexOf(part, offset)
                    if (index < 0 || index + part.length > end) return false
                    offset = index + part.length
                }
                return true
            }
            // Operators may deliver a Ukrainian number as 0XXXXXXXXX while the rule starts with 380.
            val national = parts.first().startsWith("380") && raw.length == 10 && raw.startsWith("0")
            return match(n) || match(raw) || (national && match("38$raw"))
        }
        val p = normalize(pattern)
        if (p.isEmpty() || n.isEmpty()) return false
        // Compare the last 7 to 10 digits of full numbers
        // to tolerate differences in country codes and formatting.
        if (p.length >= FULL_NUMBER_DIGITS && n.length >= FULL_NUMBER_DIGITS) {
            val k = minOf(p.length, n.length, 10)
            return p.takeLast(k) == n.takeLast(k)
        }
        // Match short patterns such as 8800 as substrings.
        return n.contains(p) || raw.contains(p)
    }
}
