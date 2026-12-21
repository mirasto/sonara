package com.sonara.legacy.service

import com.sonara.legacy.logic.LocalReset

import android.telecom.Call
import android.telecom.CallScreeningService
import com.sonara.legacy.data.Action
import com.sonara.legacy.data.Db
import com.sonara.legacy.data.NotifRecord
import com.sonara.legacy.data.Prefs
import com.sonara.legacy.logic.CallMatcher
import com.sonara.legacy.logic.Modes
import com.sonara.legacy.logic.RuleCache
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Incoming call screening service. */
class CallScreener : CallScreeningService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onScreenCall(details: Call.Details) {
        if (details.callDirection != Call.Details.DIRECTION_INCOMING) {
            respondToCall(details, CallResponse.Builder().build())
            return
        }
        val prefs = Prefs.get(this)
        val generation = LocalReset.generation
        if (generation % 2L != 0L || !prefs.callsEnabled || !prefs.enabled) {
            respondToCall(details, CallResponse.Builder().build())
            return
        }
        val number = details.handle?.schemeSpecificPart.orEmpty()

        val rules = RuleCache.callRulesNow(this)
        val allowRule = rules.firstOrNull { it.action == Action.ALLOW && CallMatcher.matches(it.pattern, number) }
        val blockRule = rules.firstOrNull { it.action == Action.BLOCK && CallMatcher.matches(it.pattern, number) }
        val whitelistMode = prefs.callMode == "WHITELIST" ||
                (prefs.nightCallsWhitelistOnly && Modes.isNightNow(prefs))

        // Allow rules take precedence over block rules.
        val block = when {
            allowRule != null -> false
            whitelistMode -> true
            else -> blockRule != null
        }
        val matched = if (block) blockRule else allowRule
        if (matched != null) {
            scope.launch {
                try { Db.get(this@CallScreener).ruleDao().incCallHit(matched.id) } catch (_: Exception) {}
            }
        }

        val response = if (block) {
            CallResponse.Builder()
                .setDisallowCall(true)
                .setRejectCall(true)
                .setSkipNotification(true)
                .build()
        } else {
            CallResponse.Builder().build()
        }
        respondToCall(details, response)

        if (prefs.logCalls) {
            scope.launch {
                if (generation != LocalReset.generation) return@launch
                Db.get(this@CallScreener).notifDao().insert(
                    NotifRecord(
                        pkg = "call",
                        appLabel = "Дзвінок",
                        title = number.ifBlank { "Прихований номер" },
                        text = if (block) "Заблоковано" else "Дозволено",
                        postedAt = System.currentTimeMillis(),
                        verdict = if (block) Action.BLOCK else Action.ALLOW,
                        verdictSource = "Правила дзвінків (" +
                                (if (prefs.nightCallsWhitelistOnly && Modes.isNightNow(prefs)) "ніч, дозволені номери"
                                else if (prefs.callMode == "WHITELIST") "дозволені номери" else "заблоковані номери") + ")",
                        isCall = true,
                    )
                )
            }
        }
    }
}
