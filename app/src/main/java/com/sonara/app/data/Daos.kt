package com.sonara.app.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

data class PreviewRow(
    val id: Long, val pkg: String, val appLabel: String, val title: String, val text: String, val postedAt: Long,
)

data class NotificationSource(val pkg: String, val name: String, val total: Int)

data class LabelState(val id: Long, val userLabel: String?, val correctedAfter: Long?)

data class MlRun(val pkg: String, val confident: Int)

/** Number of saved notifications with one decision from one app. */
data class VerdictCount(val pkg: String, val isCall: Boolean, val verdict: String, val total: Int)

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

    @Query("""SELECT * FROM notif WHERE (:verdict IS NULL OR verdict = :verdict)
        AND pkg NOT GLOB 'com.sonara.app.qa[0-9]*' AND (:app IS NULL OR pkg = :app) AND postedAt >= :since
        AND (:labeled = 0 OR userLabel IS NOT NULL)
        AND (:calls = 1 OR isCall = 0) AND (:onlyCalls = 0 OR isCall = 1)
        AND (:background = 1 OR background = 0)
        ORDER BY postedAt DESC, id DESC LIMIT 1500""")
    fun filtered(verdict: String?, app: String?, since: Long, labeled: Boolean,
                 calls: Boolean, onlyCalls: Boolean, background: Boolean = true): Flow<List<NotifRecord>>

    /** Totals for every decision, with the same filters as [filtered] but no row limit. */
    @Query("""SELECT pkg, isCall, verdict, COUNT(*) AS total FROM notif
        WHERE pkg NOT GLOB 'com.sonara.app.qa[0-9]*' AND postedAt >= :since
        AND (:labeled = 0 OR userLabel IS NOT NULL)
        AND (:calls = 1 OR isCall = 0) AND (:onlyCalls = 0 OR isCall = 1)
        AND (:background = 1 OR background = 0)
        GROUP BY pkg, isCall, verdict""")
    fun verdictCounts(since: Long, labeled: Boolean, calls: Boolean, onlyCalls: Boolean,
                      background: Boolean = true): Flow<List<VerdictCount>>

    @Query("""SELECT * FROM notif WHERE pkg NOT GLOB 'com.sonara.app.qa[0-9]*'
        AND (:calls = 1 OR isCall = 0) AND (:background = 1 OR background = 0)
        ORDER BY postedAt DESC, id DESC LIMIT :limit""")
    fun recent(calls: Boolean, limit: Int, background: Boolean = true): Flow<List<NotifRecord>>

    /** One page of rows older than the row [beforeTime], [beforeId], with the same filters as [filtered]. */
    @Query("""SELECT * FROM notif WHERE (:verdict IS NULL OR verdict = :verdict)
        AND pkg NOT GLOB 'com.sonara.app.qa[0-9]*' AND postedAt >= :since
        AND (:labeled = 0 OR userLabel IS NOT NULL)
        AND (:calls = 1 OR isCall = 0) AND (:onlyCalls = 0 OR isCall = 1)
        AND (:background = 1 OR background = 0)
        AND (postedAt < :beforeTime OR (postedAt = :beforeTime AND id < :beforeId))
        ORDER BY postedAt DESC, id DESC LIMIT :limit""")
    suspend fun olderPage(verdict: String?, since: Long, labeled: Boolean, calls: Boolean,
                          onlyCalls: Boolean, beforeTime: Long, beforeId: Long, limit: Int,
                          background: Boolean = true): List<NotifRecord>

    @Query("SELECT pkg, MAX(appLabel) AS name, COUNT(*) AS total FROM notif WHERE isCall = 0 AND pkg NOT GLOB 'com.sonara.app.qa[0-9]*' GROUP BY pkg ORDER BY name")
    fun sources(): Flow<List<NotificationSource>>

    @Query("""SELECT * FROM notif WHERE isCall = 0 AND userLabel IS NULL
        AND verdictSource LIKE 'ML?%' ORDER BY postedAt DESC, id DESC""")
    fun pendingReview(): Flow<List<NotifRecord>>

    @Query("SELECT * FROM notif WHERE isCall = 0 AND userLabel IS NOT NULL")
    fun trainingExamples(): Flow<List<NotifRecord>>

    // Only decisions actually made by ML, after the most recent corrected prediction.
    @Query("""WITH corrections AS (
        SELECT pkg, MAX(COALESCE(correctedAfter, id)) AS lastId FROM notif
        WHERE isCall = 0 AND verdictSource LIKE 'ML · %' AND userLabel != verdict
            AND (imported = 0 OR correctedAfter IS NOT NULL) GROUP BY pkg
    )
    SELECT n.pkg AS pkg, COUNT(*) AS confident FROM notif AS n
    LEFT JOIN corrections AS c ON c.pkg = n.pkg
    WHERE n.isCall = 0 AND n.imported = 0 AND n.verdictSource LIKE 'ML · %' AND n.id > COALESCE(c.lastId, 0)
    GROUP BY n.pkg""")
    fun mlRuns(): Flow<List<MlRun>>

    @Query("SELECT id, userLabel, correctedAfter FROM notif WHERE id IN (:ids)")
    suspend fun labelStates(ids: List<Long>): List<LabelState>

    @Query("""UPDATE notif SET userLabel = :label, correctedAfter = CASE
        WHEN :label != verdict AND verdictSource LIKE 'ML · %' THEN (SELECT MAX(id) FROM notif)
        ELSE NULL END WHERE id IN (:ids) AND userLabel IS NOT :label""")
    suspend fun labelMany(ids: List<Long>, label: String?): Int

    @Query("""SELECT pkg, MAX(appLabel) AS name,
        CAST(strftime('%H', postedAt / 1000, 'unixepoch', 'localtime') AS INTEGER) AS hour,
        SUM(CASE WHEN verdict = 'ALLOW' THEN 1 ELSE 0 END) AS allowed,
        SUM(CASE WHEN verdict = 'SILENCE' THEN 1 ELSE 0 END) AS quiet,
        SUM(CASE WHEN verdict = 'BLOCK' THEN 1 ELSE 0 END) AS blocked,
        SUM(CASE WHEN verdictSource LIKE 'ML%' AND userLabel IS NOT NULL THEN 1 ELSE 0 END) AS reviewed,
        SUM(CASE WHEN verdictSource LIKE 'ML%' AND userLabel != verdict THEN 1 ELSE 0 END) AS corrected
        FROM notif WHERE isCall = 0 AND pkg NOT GLOB 'com.sonara.app.qa[0-9]*' AND postedAt >= :since AND postedAt < :until
        AND (:background = 1 OR background = 0) GROUP BY pkg, hour""")
    fun traffic(since: Long, until: Long, background: Boolean = true): Flow<List<Traffic>>

    suspend fun setLabel(id: Long, label: String?) {
        labelMany(listOf(id), label)
    }

    @Query("""UPDATE notif SET userLabel = :previous, correctedAfter = :boundary
        WHERE id IN (:ids) AND userLabel IS :applied""")
    suspend fun undoLabels(ids: List<Long>, applied: String?, previous: String?, boundary: Long?): Int

    @Query("""UPDATE notif SET userLabel = NULL, correctedAfter = NULL
        WHERE isCall = 0 AND (userLabel IS NOT NULL OR correctedAfter IS NOT NULL)""")
    suspend fun clearTrainingLabels()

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

    @Query("""SELECT id, pkg, appLabel, title, text, postedAt FROM notif
        WHERE isCall=0 AND id < :before AND (:pkg IS NULL OR pkg=:pkg)
        AND verdictSource != 'Дзвінок або системна подія'
        ORDER BY id DESC LIMIT 512""")
    suspend fun previewPage(pkg: String?, before: Long): List<PreviewRow>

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

    @Query("""UPDATE sender_rule SET pkg=:pkg, pattern=:pattern, inText=:inText,
        action=:action, contentMode=:mode, titleFilter=:title WHERE id=:id""")
    suspend fun editSender(id: Long, pkg: String?, pattern: String, inText: Boolean,
                           action: String, mode: String?, title: String?): Int

    @Query("DELETE FROM sender_rule WHERE id = :id")
    suspend fun deleteSenderRule(id: Long)

    @Query("SELECT * FROM sender_rule ORDER BY id")
    fun senderRules(): Flow<List<SenderRule>>

    @Query("SELECT * FROM sender_rule ORDER BY id")
    suspend fun senderRulesSnapshot(): List<SenderRule>

    // Call rules
    @Insert
    suspend fun insertCallRule(r: CallRule)

    @androidx.room.Update
    suspend fun updateCallRule(r: CallRule)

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
