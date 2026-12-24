package com.sonara.app

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.sonara.app.data.*
import java.security.KeyStore
import kotlinx.coroutines.runBlocking
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

/** Uses its own file, key and preference names. The archive of the installed app is not touched. */
class DbEncryptionTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext
    private val sp = app.getSharedPreferences("enctest", 0)
    private val subject get() = DbEncryption(app, "enctest", sp)
    private fun file(name: String) = app.getDatabasePath(name)

    @Before @After fun clean() {
        subject.run { listOf(plainName, encryptedName, lostName) }.forEach { app.deleteDatabase(it) }
        sp.edit().clear().commit()
        app.getSharedPreferences("enctest_vault", 0).edit().clear().commit()
        KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry("enctest_db_key")
    }

    private fun plain() = Room.databaseBuilder(app, Db::class.java, subject.plainName).build()
    private fun encrypted(): Db {
        DbEncryption.loadLibrary()
        return Room.databaseBuilder(app, Db::class.java, subject.encryptedName)
            .openHelperFactory(SupportOpenHelperFactory(subject.vault.load())).build()
    }
    private fun row(i: Int) = NotifRecord(pkg = "bank", appLabel = "Банк", title = "Код $i", text = "Секрет $i",
        postedAt = i.toLong(), verdict = Action.ALLOW, verdictSource = "QA", userLabel = if (i % 2 == 0) Action.SILENCE else null)

    @Test fun movesArchiveAndRemovesPlainFile() = runBlocking {
        val source = plain()
        // Leave the last writes in the WAL file, as an interrupted process would.
        source.notifDao().insertAll((1..1500).map(::row))
        source.ruleDao().upsertAppRule(AppRule("bank", "Банк", Action.ALLOW, 7))
        source.ruleDao().insertSenderRule(SenderRule(pkg = null, pattern = "Код", inText = true, action = Action.BLOCK, hits = 3))
        source.ruleDao().insertCallRule(CallRule(pattern = "+38044*", action = Action.BLOCK))
        source.bayesDao().insertAll(listOf(BayesToken("код", Action.ALLOW, 5)))
        val rows = source.notifDao().allRecords()
        val senders = source.ruleDao().senderRulesSnapshot()
        val calls = source.ruleDao().callRulesSnapshot()
        source.close()

        val started = System.nanoTime()
        assertTrue(subject.prepare())
        println("encryption ms=${(System.nanoTime() - started) / 1_000_000}")
        assertFalse(file(subject.plainName).exists())
        assertFalse(file(subject.plainName + "-wal").exists())
        val bytes = String(file(subject.encryptedName).readBytes(), Charsets.UTF_8)
        assertFalse(bytes.contains("SQLite format") || bytes.contains("Секрет"))

        // The next start opens the same data and keeps accepting new rows.
        assertTrue(subject.prepare())
        val target = encrypted()
        try {
            assertEquals(rows, target.notifDao().allRecords())
            assertEquals(senders, target.ruleDao().senderRulesSnapshot())
            assertEquals(calls, target.ruleDao().callRulesSnapshot())
            assertEquals(7L, target.ruleDao().appRule("bank")?.hits)
            assertEquals(1, target.bayesDao().all().size)
            assertEquals(1501L, target.notifDao().insert(row(1501)))
        } finally { target.close() }
    }

    @Test fun readsUnfinishedWal() = runBlocking {
        val source = plain()
        try {
            source.notifDao().insertAll((1..50).map(::row))
            assertTrue(file(subject.plainName + "-wal").length() > 0)
            // Copy the live files to imitate a process that was killed.
            val copy = DbEncryption(app, "enctest2", sp)
            try {
                for (suffix in listOf("", "-wal")) file(subject.plainName + suffix).copyTo(file(copy.plainName + suffix), true)
                assertTrue(copy.prepare())
                DbEncryption.loadLibrary()
                val target = Room.databaseBuilder(app, Db::class.java, copy.encryptedName)
                    .openHelperFactory(SupportOpenHelperFactory(copy.vault.load())).build()
                try { assertEquals(50, target.notifDao().allRecords().size) } finally { target.close() }
            } finally {
                app.deleteDatabase(copy.plainName)
                app.deleteDatabase(copy.encryptedName)
                app.getSharedPreferences("enctest2_vault", 0).edit().clear().commit()
                KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry("enctest2_db_key")
            }
        } finally { source.close() }
    }

    @Test fun interruptedMoveStartsOver() = runBlocking {
        plain().run { notifDao().insertAll((1..5).map(::row)); close() }
        // A half-written target without the completion flag.
        file(subject.encryptedName).writeBytes(ByteArray(5000) { 1 })
        assertTrue(subject.prepare())
        val target = encrypted()
        try { assertEquals(5, target.notifDao().allRecords().size) } finally { target.close() }
    }

    @Test fun unreadableSourceIsKept() {
        val source = file(subject.plainName).apply { parentFile!!.mkdirs(); writeBytes(ByteArray(8192) { 7 }) }
        assertFalse(subject.prepare())
        assertEquals(8192L, source.length())
        assertFalse(file(subject.encryptedName).exists())
        assertFalse(sp.getBoolean(DbEncryption.FLAG, false))
    }

    @Test fun lostKeyStartsNewArchive() = runBlocking {
        assertTrue(subject.prepare())
        encrypted().run { notifDao().insertAll((1..5).map(::row)); close() }
        assertFalse(subject.vault.isLost())
        KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry("enctest_db_key")
        assertTrue(subject.vault.isLost())
        assertTrue(subject.prepare())
        assertTrue(sp.getBoolean(DbEncryption.LOST, false))
        assertTrue(file(subject.lostName).exists())
        val target = encrypted()
        try { assertTrue(target.notifDao().allRecords().isEmpty()) } finally { target.close() }
    }
}
