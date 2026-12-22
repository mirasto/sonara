package com.sonara.app

import android.net.Uri
import android.os.Bundle
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.sonara.app.data.*
import com.sonara.app.logic.*
import com.sonara.app.service.Sounder
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assume.assumeTrue
import kotlin.system.measureNanoTime

/** Opt-in synthetic probes. Run seed and read in separate instrumentation processes. */
class AuditTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val ctx = inst.targetContext
    private val pkg = "example.audit.synthetic"
    private fun row(n: Int) = NotifRecord(pkg = pkg, appLabel = "QA", title = "QA",
        text = "Order $n", postedAt = 100000L + n, verdict = Action.ALLOW, verdictSource = "ML · QA")
    private fun report(s: String) = inst.sendStatus(2, Bundle().apply { putString("audit", s) })

    @Before fun guard() {
        assumeTrue(ctx.packageName == "com.sonara.app.qa110")
        assumeTrue(InstrumentationRegistry.getArguments().getString("audit") == "true")
    }

    @Test fun vibration() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("vibrate") == "true")
        val p = Prefs.get(ctx)
        val old = p.quickMode
        val night = p.nightEnabled
        try {
            p.nightEnabled = false
            p.quickMode = Modes.VIBRATE
            check(Modes.notificationMode(p) == Modes.VIBRATE)
            Sounder.notifyAllowed(ctx, pkg)
            Thread.sleep(450)
        } finally {
            p.quickMode = old
            p.nightEnabled = night
        }
    }

    @Test fun seed() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("restart") == "seed")
        val dao = Db.get(ctx).ruleDao()
        check(dao.appRule(pkg) == null)
        dao.upsertAppRule(AppRule(pkg, "QA", Action.SILENCE))
    }

    @Test fun read() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("restart") == "read")
        val dao = Db.get(ctx).ruleDao()
        try {
            check(dao.appRule(pkg)?.action == Action.SILENCE)
            check(RuleEngine(ctx).decide(pkg, "QA", "QA").action == Action.SILENCE)
        } finally { dao.deleteAppRule(pkg) }
    }

    @Test fun legacyRuleTables() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(ctx, Db::class.java).build()
        try {
            val sql = db.openHelper.writableDatabase
            val tables = listOf("app_rule", "sender_rule", "call_rule")
            for (table in tables) {
                sql.execSQL("DROP TABLE $table")
                sql.execSQL("CREATE TABLE $table (id INTEGER PRIMARY KEY, action TEXT NOT NULL)")
                sql.execSQL("INSERT INTO $table VALUES (1, 'BLOCK')")
            }
            // Probe the private first migration without exposing it in the release API.
            val first = Db::class.java.getDeclaredField("MIGRATION_1_2").apply { isAccessible = true }
                .get(null) as androidx.room.migration.Migration
            first.migrate(sql)
            Db.MIGRATION_2_3.migrate(sql)
            for (table in tables) {
                sql.query("SELECT action, hits FROM $table").use {
                    check(it.moveToFirst() && it.getString(0) == Action.BLOCK && it.getLong(1) == 0L)
                }
            }
        } finally { db.close() }
    }

    @Test fun correctionAndMerge() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(ctx, Db::class.java).build()
        val file = File.createTempFile("audit", ".json", ctx.cacheDir)
        try {
            val d = db.notifDao()
            val id = d.insert(row(0).copy(text = "Transfer", userLabel = Action.ALLOW))
            val uri = Uri.fromFile(file)
            check(DataIO.export(ctx, uri, true, false, db = db))
            d.insertAll(listOf("Credit", "Debit", "Balance", "Account", "Invoice").mapIndexed { i, text ->
                row(i + 1).copy(text = text, userLabel = if (i < 3) Action.ALLOW else null)
            })
            d.setLabel(id, Action.SILENCE)
            val runs = d.mlRuns().first().singleOrNull()?.confident ?: 0
            report("afterCorrection=$runs state=" + learningSnapshot(emptyList(), d.labeled()).state(pkg, runs))
            checkNotNull(DataIO.inspect(ctx, uri)).use { checkNotNull(DataIO.restore(ctx, it, db)) }
            val same = d.labeled().filter { it.postedAt == row(0).postedAt }
            report("restoredSameEvent=" + same.size + " labels=" + same.map { it.userLabel })
            check(same.single().userLabel == Action.SILENCE && runs == 0)
            check(d.undoLabels(listOf(id), Action.SILENCE, Action.ALLOW, null) == 1)
            check(d.mlRuns().first().single().confident == 6)
            d.setLabel(id, Action.SILENCE)
            d.insertAll((10..14).map { row(it).copy(imported = true) })
            check(d.mlRuns().first().isEmpty())
            d.insertAll((15..19).map { row(it) })
            check(d.mlRuns().first().single().confident == 5)
            d.setLabel(id, null)
            d.insert(row(0).copy(text = "Another event"))
            checkNotNull(DataIO.inspect(ctx, uri)).use {
                check(DataIO.restore(ctx, it, db)?.restoredLabels == 1)
                check(DataIO.restore(ctx, it, db)?.restoredLabels == 0)
            }
            val atSameTime = d.allRecords().filter { it.postedAt == row(0).postedAt }
            check(atSameTime.size == 2 && atSameTime.single { it.id == id }.userLabel == Action.ALLOW)
        } finally {
            file.delete()
            db.close()
        }
    }

    // Run in a separate instrumentation process. Archive grouping also exercises
    // the parser used by ML, so its workload can affect later decision timings.
    @Test fun isolatedDecisions() = runBlocking {
        val engine = RuleEngine(ctx)
        engine.preview(pkg, Action.ML)
        suspend fun sample(phase: String) {
            val times = List(500) { measureNanoTime { engine.decide(pkg, "QA", "Order $it") } / 1000 }.sorted()
            report("isolatedUs phase=$phase median=" + times[249] + " p95=" + times[474])
        }
        sample("initial")
        repeat(5000) { engine.decide(pkg, "QA", "Order $it") }
        sample("warm")
    }

    @Test fun archiveSizes() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(ctx, Db::class.java).build()
        try {
            val d = db.notifDao()
            val engine = RuleEngine(ctx)
            val rule = SenderRule(pkg = pkg, pattern = "Order", inText = false,
                action = Action.SILENCE, contentMode = "PHRASE")
            for (size in listOf(100, 1500, 10000)) {
                d.clearAll()
                d.insertAll((1..size).map { row(it).copy(verdictSource = "ML? QA") })
                suspend fun median(block: suspend () -> Unit) =
                    List(3) { measureNanoTime { block() } / 1000 }.sorted()[1]
                val list = median {
                    check(d.filtered(null, null, 0, false, false, false).first().size == minOf(size, 1500))
                }
                val learning = median { learningSnapshot(d.pendingReview().first(), d.trainingExamples().first()) }
                val preview = median { previewRule(db, rule) }
                report("size=$size listUs=$list learningUs=$learning previewUs=$preview")
            }
            engine.preview(pkg, Action.ML)
            val times = List(500) { measureNanoTime { engine.decide(pkg, "QA", "Order $it") } / 1000 }.sorted()
            report("engineUs median=" + times[249] + " p95=" + times[474])
        } finally { db.close() }
    }
}
