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
import com.sonara.app.logic.Event
import com.sonara.app.logic.Modes
import com.sonara.app.logic.RuleCache
import com.sonara.app.logic.decideCall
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
        if (generation % 2L != 0L || !prefs.callsEnabled) {
            respondToCall(details, CallResponse.Builder().build())
            return
        }
        val number = details.handle?.schemeSpecificPart.orEmpty()

        val night = prefs.nightCallsWhitelistOnly && Modes.isNightNow(prefs)
        val rules = RuleCache.callRulesNow(this)
        if (rules == null) {
            // A missed call is worse than an unwanted one.
            respondToCall(details, CallResponse.Builder().build())
            Diagnostics.record(Event.DATABASE_ERROR)
            return
        }
        val decision = decideCall(number, rules, prefs.callMode == "WHITELIST" || night) {
            Contacts.containsOrUnknown(this, number)
        }
        val block = decision.block
        decision.rule?.let { rule ->
            scope.launch {
                try { Db.get(this@CallScreener).ruleDao().incCallHit(rule.id) } catch (_: Exception) {}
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
                // An uncaught error here would stop the whole process, including the listener.
                try { Db.get(this@CallScreener).notifDao().insert(
                    NotifRecord(
                        pkg = "call",
                        appLabel = appString(R.string.call),
                        title = number.ifBlank { appString(R.string.hidden_number) },
                        text = if (block) appString(R.string.blocked) else appString(R.string.allowed),
                        postedAt = System.currentTimeMillis(),
                        verdict = if (block) Action.BLOCK else Action.ALLOW,
                        verdictSource = appString(R.string.call_rules) +
                                (if (night) appString(R.string.night_allowed_numbers)
                                else if (prefs.callMode == "WHITELIST") appString(R.string.allowed_numbers) else appString(R.string.blocked_numbers)) + ")",
                        isCall = true,
                    )
                ) } catch (_: Exception) {
                    Diagnostics.record(Event.DATABASE_ERROR)
                }
            }
        }
    }
}
