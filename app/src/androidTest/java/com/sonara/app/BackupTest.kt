package com.sonara.app

import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.sonara.app.data.*
import com.sonara.app.logic.DataIO
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class BackupTest {
    private val base = InstrumentationRegistry.getInstrumentation().targetContext
    private val sandbox = object : ContextWrapper(base) {
        override fun getSharedPreferences(name: String, mode: Int) =
            base.getSharedPreferences("backup_test", Context.MODE_PRIVATE)
        override fun getFilesDir() = File(base.cacheDir, "backup_test").apply { mkdirs() }
    }

    @Test fun migrationKeepsArchiveAndLabels() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(base, Db::class.java).build()
        try {
            val sql = db.openHelper.writableDatabase
            sql.execSQL("DROP TABLE notif")
            sql.execSQL("""CREATE TABLE notif (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                pkg TEXT NOT NULL, appLabel TEXT NOT NULL, title TEXT NOT NULL, text TEXT NOT NULL,
                postedAt INTEGER NOT NULL, verdict TEXT NOT NULL, verdictSource TEXT NOT NULL,
                userLabel TEXT, isCall INTEGER NOT NULL)""")
            sql.execSQL("INSERT INTO notif VALUES (1, 'qa', 'QA', 'A', 'B', 100, 'ALLOW', 'ML · QA', 'SILENCE', 0)")
            Db.MIGRATION_3_4.migrate(sql)
            Db.MIGRATION_4_5.migrate(sql)
            Db.MIGRATION_6_7.migrate(sql)
            val row = db.notifDao().labeled().single()
            assertEquals(Action.SILENCE, row.userLabel)
            assertNull(row.correctedAfter)
            assertFalse(row.imported)
            assertNull(row.outcome)
            assertFalse(row.background)
        } finally { db.close() }
    }

    @Test fun migrationKeepsSenderAndPreviewIsReadOnly() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(base, Db::class.java).build()
        try {
            val sql = db.openHelper.writableDatabase
            sql.execSQL("DROP TABLE sender_rule")
            sql.execSQL("""CREATE TABLE sender_rule (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                pkg TEXT, pattern TEXT NOT NULL, inText INTEGER NOT NULL, action TEXT NOT NULL, hits INTEGER NOT NULL)""")
            sql.execSQL("INSERT INTO sender_rule VALUES (1, NULL, 'abc', 1, 'BLOCK', 5)")
            Db.MIGRATION_2_3.migrate(sql)
            val legacy = db.ruleDao().senderRulesSnapshot().single()
            assertTrue(legacy.inText)
            assertNull(legacy.contentMode)
            val row = NotifRecord(pkg = "chat", appLabel = "Test", title = "abc", text = "test",
                postedAt = 1000, verdict = "BLOCK", verdictSource = "old")
            db.notifDao().insertAll(List(201) { row } + row.copy(isCall = true))
            val draft = SenderRule(pkg = "chat", pattern = "test", inText = false,
                action = Action.ALLOW, contentMode = "PHRASE")
            val preview = com.sonara.app.logic.previewRule(db, draft)
            assertEquals(201, preview.total)
            assertEquals(201, preview.overrides)
            assertEquals(0, preview.recent)
            assertEquals(20, preview.examples.size)
            assertEquals(5L, db.ruleDao().senderRulesSnapshot().single().hits)
            db.ruleDao().insertSenderRule(draft.copy(titleFilter = "abc"))
            assertEquals(201, com.sonara.app.logic.previewRule(db, draft).loses)
        } finally { db.close() }
    }

    @Test fun legacyOptionsAreIgnored() {
        val values = org.json.JSONObject().put("dnd", false).put("mlProtect", true).put("mlBlock", .91)
        val prefs = sandbox.getSharedPreferences("sonara", 0)
        prefs.edit().clear().commit()
        try {
            com.sonara.app.logic.BackupSettings(sandbox).prepare(values, emptyList()).commit()
            assertFalse(prefs.contains("dnd"))
            assertFalse(prefs.contains("mlProtect"))
            assertEquals(.91f, prefs.getFloat("mlBlock", 0f), 0f)
        } finally { prefs.edit().clear().commit() }
    }

    @Test fun restoreAndValidate() = runBlocking {
        val prefs = sandbox.getSharedPreferences("sonara", 0)
        val source = Room.inMemoryDatabaseBuilder(base, Db::class.java).build()
        val target = Room.inMemoryDatabaseBuilder(base, Db::class.java).build()
        val backup = File(sandbox.filesDir, "all.json")
        val uri = Uri.fromFile(backup)
        try {
            val bytes = ByteArray(100000) { it.toByte() }
            val track = File(sandbox.filesDir, "sounds/tone.mp3")
            track.parentFile!!.mkdirs()
            track.writeBytes(bytes)
            prefs.edit().clear().putString("appSound.chat", Uri.fromFile(track).toString())
                .putFloat("mlThreshold", 0.81f).putInt("nightStart", 1234)
                .putFloat("mlBlock", .97f).putFloat("mlQuiet", .88f)
                .putBoolean("dbEncrypted", true).commit()
            source.ruleDao().upsertAppRule(AppRule("chat", "Chat", Action.ALLOW))
            source.ruleDao().insertSenderRule(SenderRule(pkg = null, pattern = "abc", inText = true, action = Action.BLOCK))
            source.ruleDao().insertSenderRule(SenderRule(pkg = "chat", pattern = "abc", inText = false,
                action = Action.SILENCE, contentMode = "ANY", titleFilter = "Тест"))
            source.ruleDao().insertCallRule(CallRule(pattern = "123", action = Action.ALLOW))
            source.notifDao().insert(NotifRecord(pkg = "chat", appLabel = "Chat", title = "Тест",
                text = "Text", postedAt = 1700000000123, verdict = "ALLOW", verdictSource = "rule", userLabel = "SILENCE"))
            assertTrue(DataIO.export(sandbox, uri, true, true, db = source))
            track.delete()
            prefs.edit().clear().commit()
            checkNotNull(DataIO.inspect(sandbox, uri)).use {
                assertEquals(4, it.rules)
                assertEquals(1, it.labels)
                assertEquals(1, it.melodies)
                assertEquals(1, DataIO.restore(sandbox, it, target)?.records)
                assertEquals(0, DataIO.restore(sandbox, it, target)?.records)
            }
            assertEquals(source.ruleDao().senderRulesSnapshot(), target.ruleDao().senderRulesSnapshot())
            assertEquals(1, sandbox.filesDir.walk().count { it.isFile && it.name == "tone.mp3" })
            assertTrue(target.bayesDao().all().isNotEmpty())
            assertEquals(1234, prefs.getInt("nightStart", 0))
            assertEquals(0.81f, prefs.getFloat("mlThreshold", 0f), 0f)
            assertEquals(.97f, prefs.getFloat("mlBlock", 0f), 0f)
            assertEquals(.88f, prefs.getFloat("mlQuiet", 0f), 0f)
            assertFalse(prefs.contains("dbEncrypted"))
            val sound = Uri.parse(prefs.getString("appSound.chat", ""))
            assertArrayEquals(bytes, File(sound.path!!).readBytes())
            val key = "довгий пароль".toCharArray()
            assertFalse(DataIO.isProtected(sandbox, uri))
            val locked = File(sandbox.filesDir, "all.sonara")
            val lockedUri = Uri.fromFile(locked)
            assertTrue(DataIO.export(sandbox, lockedUri, true, true, db = source, password = key))
            assertTrue(DataIO.isProtected(sandbox, lockedUri))
            assertFalse(locked.readText().contains("Тест"))
            assertNull(DataIO.inspect(sandbox, lockedUri))
            assertNull(DataIO.inspect(sandbox, lockedUri, "інший пароль".toCharArray()))
            checkNotNull(DataIO.inspect(sandbox, lockedUri, key)).use {
                assertEquals(4, it.rules)
                assertEquals(1, it.melodies)
                // Everything is already here after the first restore.
                assertEquals(0, DataIO.restore(sandbox, it, target)?.records)
            }
            backup.writeText(backup.readText().replace("Тест", "Зміна"))
            assertNull(DataIO.inspect(sandbox, uri))
            val fixture = org.json.JSONObject()
                .put("app", "sonara").put("exportedAt", 1L)
                .put("records", org.json.JSONArray("""[{"pkg":"sms","postedAt":1,"userLabel":"ALLOW"}]"""))
            for (key in listOf("appRules", "senderRules", "callRules")) fixture.put(key, org.json.JSONArray())
            for (version in listOf(1, 2, 4)) {
                fixture.put("version", version)
                backup.outputStream().use { com.sonara.app.logic.BackupJson.write(it, fixture, emptyList()) }
                if (version == 2) {
                    checkNotNull(DataIO.inspect(sandbox, uri)).use {
                        assertEquals(1, DataIO.restore(sandbox, it, target)?.records)
                    }
                } else assertNull(DataIO.inspect(sandbox, uri))
            }
            fixture.put("version", 3).put("app", "other")
            backup.outputStream().use { com.sonara.app.logic.BackupJson.write(it, fixture, emptyList()) }
            assertNull(DataIO.inspect(sandbox, uri))
            assertEquals(2, target.notifDao().allRecords().size)
        } finally {
            prefs.edit().clear().commit()
            sandbox.filesDir.deleteRecursively()
            source.close()
            target.close()
        }
    }
}
