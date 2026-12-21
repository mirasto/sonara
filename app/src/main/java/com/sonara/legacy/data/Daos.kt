package com.sonara.legacy.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

data class Traffic(
    val pkg: String, val name: String, val hour: Int,
    val allowed: Int, val quiet: Int, val blocked: Int, val reviewed: Int, val corrected: Int,
) {
    val total: Int get() = allowed + quiet + blocked
}

@Dao
interface NotifDao {
    @Insert
    suspend fun insert(r: NotifRecord): Long

    @Query("SELECT * FROM notif ORDER BY id DESC LIMIT 1500")
    fun recent(): Flow<List<NotifRecord>>

    @Query("""SELECT * FROM notif WHERE isCall = 0 AND userLabel IS NULL
        AND verdictSource LIKE 'ML?%' ORDER BY id DESC LIMIT 1500""")
    fun pendingReview(): Flow<List<NotifRecord>>

    @Query("""SELECT pkg, MAX(appLabel) AS name,
        CAST(strftime('%H', postedAt / 1000, 'unixepoch', 'localtime') AS INTEGER) AS hour,
        SUM(CASE WHEN verdict = 'ALLOW' THEN 1 ELSE 0 END) AS allowed,
        SUM(CASE WHEN verdict = 'SILENCE' THEN 1 ELSE 0 END) AS quiet,
        SUM(CASE WHEN verdict = 'BLOCK' THEN 1 ELSE 0 END) AS blocked,
        SUM(CASE WHEN verdictSource LIKE 'ML%' AND userLabel IS NOT NULL THEN 1 ELSE 0 END) AS reviewed,
        SUM(CASE WHEN verdictSource LIKE 'ML%' AND userLabel != verdict THEN 1 ELSE 0 END) AS corrected
        FROM notif WHERE isCall = 0 AND postedAt >= :since AND postedAt < :until GROUP BY pkg, hour""")
    fun traffic(since: Long, until: Long): Flow<List<Traffic>>

    @Query("UPDATE notif SET userLabel = :label WHERE id = :id")
    suspend fun setLabel(id: Long, label: String?)

    @Query("SELECT * FROM notif WHERE userLabel IS NOT NULL AND isCall = 0")
    suspend fun labeled(): List<NotifRecord>

    @Query("SELECT COUNT(*) FROM notif WHERE userLabel IS NOT NULL AND isCall = 0")
    fun labeledCount(): Flow<Int>

    @Query("DELETE FROM notif WHERE userLabel IS NULL AND postedAt < :before")
    suspend fun pruneUnlabeled(before: Long)

    @Query("DELETE FROM notif WHERE userLabel IS NULL")
    suspend fun clearUnlabeled()

    @Query("DELETE FROM notif")
    suspend fun clearAll()

    @Query("SELECT * FROM notif ORDER BY id")
    suspend fun allRecords(): List<NotifRecord>

    @Insert
    suspend fun insertAll(rs: List<NotifRecord>)
}

@Dao
interface RuleDao {
    @Query("DELETE FROM app_rule")
    suspend fun clearApps()

    @Query("DELETE FROM sender_rule")
    suspend fun clearSenders()

    @Query("DELETE FROM call_rule")
    suspend fun clearCalls()

    // App rules
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAppRule(r: AppRule)

    @Query("DELETE FROM app_rule WHERE pkg = :pkg")
    suspend fun deleteAppRule(pkg: String)

    @Query("SELECT * FROM app_rule")
    fun appRules(): Flow<List<AppRule>>

    @Query("SELECT * FROM app_rule WHERE pkg = :pkg")
    suspend fun appRule(pkg: String): AppRule?

    @Query("SELECT * FROM app_rule")
    suspend fun appRulesSnapshot(): List<AppRule>

    @Query("UPDATE app_rule SET hits = hits + 1 WHERE pkg = :pkg")
    suspend fun incAppHit(pkg: String)

    @Query("UPDATE sender_rule SET hits = hits + 1 WHERE id = :id")
    suspend fun incSenderHit(id: Long)

    @Query("UPDATE call_rule SET hits = hits + 1 WHERE id = :id")
    suspend fun incCallHit(id: Long)

    // Sender rules
    @Insert
    suspend fun insertSenderRule(r: SenderRule)

    @Query("DELETE FROM sender_rule WHERE id = :id")
    suspend fun deleteSenderRule(id: Long)

    @Query("SELECT * FROM sender_rule")
    fun senderRules(): Flow<List<SenderRule>>

    @Query("SELECT * FROM sender_rule")
    suspend fun senderRulesSnapshot(): List<SenderRule>

    // Call rules
    @Insert
    suspend fun insertCallRule(r: CallRule)

    @Query("DELETE FROM call_rule WHERE id = :id")
    suspend fun deleteCallRule(id: Long)

    @Query("SELECT * FROM call_rule")
    fun callRules(): Flow<List<CallRule>>

    @Query("SELECT * FROM call_rule")
    suspend fun callRulesSnapshot(): List<CallRule>
}

@Dao
interface BayesDao {
    @Query("DELETE FROM bayes")
    suspend fun clear()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(rows: List<BayesToken>)

    @Query("SELECT * FROM bayes")
    suspend fun all(): List<BayesToken>
}
