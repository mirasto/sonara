package com.sonara.legacy

import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.sonara.legacy.data.*
import com.sonara.legacy.logic.DataIO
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

    @Test fun restoreAndValidate() = runBlocking {
        val prefs = sandbox.getSharedPreferences("sonara_legacy", 0)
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
                .putFloat("mlBlock", .97f).putFloat("mlQuiet", .88f).putBoolean("mlProtect", false)
                .putBoolean("dbEncrypted", true).commit()
            source.ruleDao().upsertAppRule(AppRule("chat", "Chat", Action.ALLOW))
            source.ruleDao().insertSenderRule(SenderRule(pkg = null, pattern = "abc", inText = true, action = Action.BLOCK))
            source.ruleDao().insertCallRule(CallRule(pattern = "123", action = Action.ALLOW))
            source.notifDao().insert(NotifRecord(pkg = "chat", appLabel = "Chat", title = "Тест",
                text = "Text", postedAt = 1700000000123, verdict = "ALLOW", verdictSource = "rule", userLabel = "SILENCE"))
            assertTrue(DataIO.export(sandbox, uri, true, true, db = source))
            track.delete()
            prefs.edit().clear().commit()
            checkNotNull(DataIO.inspect(sandbox, uri)).use {
                assertEquals(3, it.rules)
                assertEquals(1, it.labels)
                assertEquals(1, it.melodies)
                assertEquals(1, DataIO.restore(sandbox, it, target)?.records)
                assertEquals(0, DataIO.restore(sandbox, it, target)?.records)
            }
            assertEquals(1, sandbox.filesDir.walk().count { it.isFile && it.name == "tone.mp3" })
            assertTrue(target.bayesDao().all().isNotEmpty())
            assertEquals(1234, prefs.getInt("nightStart", 0))
            assertEquals(0.81f, prefs.getFloat("mlThreshold", 0f), 0f)
            assertEquals(.97f, prefs.getFloat("mlBlock", 0f), 0f)
            assertEquals(.88f, prefs.getFloat("mlQuiet", 0f), 0f)
            assertFalse(prefs.getBoolean("mlProtect", true))
            assertFalse(prefs.contains("dbEncrypted"))
            val sound = Uri.parse(prefs.getString("appSound.chat", ""))
            assertArrayEquals(bytes, File(sound.path!!).readBytes())
            backup.writeText(backup.readText().replace("Тест", "Зміна"))
            assertNull(DataIO.inspect(sandbox, uri))
            backup.writeText("""{"app":"sonara_legacy","version":1,"records":[{"pkg":"sms","postedAt":1,"userLabel":"ALLOW"}]}""")
            checkNotNull(DataIO.inspect(sandbox, uri)).use {
                assertTrue(it.legacy)
                assertEquals(1, DataIO.restore(sandbox, it, target)?.records)
            }
            assertEquals(2, target.notifDao().allRecords().size)
        } finally {
            prefs.edit().clear().commit()
            sandbox.filesDir.deleteRecursively()
            source.close()
            target.close()
        }
    }
}
