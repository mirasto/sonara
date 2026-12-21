package com.sonara.app.service

import com.sonara.app.AppLanguage.string as appString
import com.sonara.app.R
import com.sonara.app.logic.LocalReset

import android.telecom.Call
import android.telecom.CallScreeningService
import com.sonara.app.data.Action
import com.sonara.app.data.Db
import com.sonara.app.data.NotifRecord
import com.sonara.app.data.Prefs
import com.sonara.app.logic.CallMatcher
import com.sonara.app.logic.Modes
import com.sonara.app.logic.RuleCache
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
                        appLabel = appString(R.string.call),
                        title = number.ifBlank { appString(R.string.hidden_number) },
                        text = if (block) appString(R.string.blocked) else appString(R.string.allowed),
                        postedAt = System.currentTimeMillis(),
                        verdict = if (block) Action.BLOCK else Action.ALLOW,
                        verdictSource = appString(R.string.call_rules) +
                                (if (prefs.nightCallsWhitelistOnly && Modes.isNightNow(prefs)) appString(R.string.night_allowed_numbers)
                                else if (prefs.callMode == "WHITELIST") appString(R.string.allowed_numbers) else appString(R.string.blocked_numbers)) + ")",
                        isCall = true,
                    )
                )
            }
        }
    }
}
