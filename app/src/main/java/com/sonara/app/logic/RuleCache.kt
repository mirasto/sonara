package com.sonara.app.logic

import android.content.Context
import android.os.SystemClock
import com.sonara.app.data.AppRule
import com.sonara.app.data.CallRule
import com.sonara.app.data.Db
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

internal fun Db.matchingRules() = ruleDao().senderRules()
    .map { rows -> rows.map { it.copy(hits = 0) } }.distinctUntilChanged()

/**
 * The notification and call filters read cached rules synchronously.
 * Room flows keep the cache current.
 */
object RuleCache {
    private const val MAX_RETRY_MS = 10 * 60_000L
    @Volatile var appRules: Map<String, AppRule> = emptyMap(); private set
    @Volatile private var senderRules = RuleSet(emptyList())
    @Volatile var callRules: List<CallRule> = emptyList(); private set

    @Volatile private var appLoaded = false
    @Volatile private var senderLoaded = false
    @Volatile private var callLoaded = false
    @Volatile private var started = false

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    internal fun clearAfterReset() {
        appRules = emptyMap()
        senderRules = RuleSet(emptyList())
        callRules = emptyList()
    }

    fun start(context: Context) {
        if (started) return
        synchronized(this) {
            if (started) return
            started = true
        }
        val appCtx = context.applicationContext
        keepFresh {
            Db.get(appCtx).ruleDao().appRules().collect {
                appRules = it.associateBy { r -> r.pkg }; appLoaded = true
            }
        }
        keepFresh {
            Db.get(appCtx).matchingRules().collect {
                senderRules = RuleSet(it)
                senderLoaded = true
            }
        }
        keepFresh {
            Db.get(appCtx).ruleDao().callRules().collect {
                callRules = it; callLoaded = true
            }
        }
    }

    // The encrypted database may be unavailable before first unlock. Retry less and less often,
    // so a database that stays broken does not drain the battery.
    private fun keepFresh(collect: suspend () -> Unit) {
        scope.launch {
            var wait = 5_000L
            while (true) {
                val started = SystemClock.elapsedRealtime()
                try {
                    collect()
                } catch (_: Exception) {
                }
                if (SystemClock.elapsedRealtime() - started > MAX_RETRY_MS) wait = 5_000L
                delay(wait)
                wait = (wait * 2).coerceAtMost(MAX_RETRY_MS)
            }
        }
    }

    /** Read the rules now. Room delivers a change to the flows above with a delay. */
    internal suspend fun refresh(context: Context) {
        val dao = Db.get(context).ruleDao()
        appRules = dao.appRulesSnapshot().associateBy { it.pkg }
        appLoaded = true
        senderRules = RuleSet(dao.senderRulesSnapshot().map { it.copy(hits = 0) })
        senderLoaded = true
    }

    /** The first synchronous lookup may block on a cold start. Null means that rules cannot be read. */
    fun callRulesNow(context: Context): List<CallRule>? {
        if (callLoaded) return callRules
        return try {
            runBlocking { Db.get(context).ruleDao().callRulesSnapshot() }
        } catch (_: Exception) {
            null
        }
    }

    suspend fun appRule(context: Context, pkg: String): AppRule? =
        if (appLoaded) appRules[pkg] else Db.get(context).ruleDao().appRule(pkg)

    internal suspend fun senderRulesNow(context: Context): RuleSet =
        if (senderLoaded) senderRules else RuleSet(Db.get(context).ruleDao().senderRulesSnapshot())
}
