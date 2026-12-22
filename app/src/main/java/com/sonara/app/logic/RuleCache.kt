package com.sonara.app.logic

import android.content.Context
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
        // The encrypted database may be unavailable before first unlock.
        // Retry after a delay.
        scope.launch {
            while (true) {
                try {
                    Db.get(appCtx).ruleDao().appRules().collect {
                        appRules = it.associateBy { r -> r.pkg }; appLoaded = true
                    }
                } catch (_: Exception) {
                }
                delay(5_000)
            }
        }
        scope.launch {
            while (true) {
                try {
                    Db.get(appCtx).matchingRules()
                        .collect {
                            senderRules = RuleSet(it)
                            senderLoaded = true
                    }
                } catch (_: Exception) {
                }
                delay(5_000)
            }
        }
        scope.launch {
            while (true) {
                try {
                    Db.get(appCtx).ruleDao().callRules().collect {
                        callRules = it; callLoaded = true
                    }
                } catch (_: Exception) {
                }
                delay(5_000)
            }
        }
    }

    /** The first synchronous call rule lookup may block on a cold start. */
    fun callRulesNow(context: Context): List<CallRule> {
        if (callLoaded) return callRules
        return try {
            runBlocking { Db.get(context).ruleDao().callRulesSnapshot() }
        } catch (_: Exception) {
            emptyList()
        }
    }

    suspend fun appRule(context: Context, pkg: String): AppRule? =
        if (appLoaded) appRules[pkg] else Db.get(context).ruleDao().appRule(pkg)

    internal suspend fun senderRulesNow(context: Context): RuleSet =
        if (senderLoaded) senderRules else RuleSet(Db.get(context).ruleDao().senderRulesSnapshot())
}
