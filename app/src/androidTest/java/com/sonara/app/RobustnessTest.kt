package com.sonara.app

import android.app.Notification
import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import android.os.Bundle
import android.os.Parcel
import android.os.Parcelable
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.sonara.app.data.*
import com.sonara.app.logic.*
import java.io.File
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

/** A class that the reader does not know, as in a notification of another app. */
class ForeignParcelable : Parcelable {
    override fun describeContents() = 0
    override fun writeToParcel(dest: Parcel, flags: Int) = dest.writeInt(1)
    companion object {
        @JvmField val CREATOR = object : Parcelable.Creator<ForeignParcelable> {
            override fun createFromParcel(source: Parcel) = ForeignParcelable().also { source.readInt() }
            override fun newArray(size: Int) = arrayOfNulls<ForeignParcelable>(size)
        }
    }
}

/** Attempts to break what works: damaged notifications, files and databases. */
class RobustnessTest {
    private val base = InstrumentationRegistry.getInstrumentation().targetContext
    private val sandbox = object : ContextWrapper(base) {
        override fun getSharedPreferences(name: String, mode: Int) =
            base.getSharedPreferences("robust_test", Context.MODE_PRIVATE)
        override fun getFilesDir() = File(base.cacheDir, "robust_test").apply { mkdirs() }
    }

    private fun memory() = Room.inMemoryDatabaseBuilder(base, Db::class.java).build()

    /** The bundle as another process receives it: parcelled, with a class loader that lacks the class. */
    private fun received(bundle: Bundle): Bundle {
        val parcel = Parcel.obtain()
        try {
            parcel.writeBundle(bundle)
            parcel.setDataPosition(0)
            return parcel.readBundle(ClassLoader.getSystemClassLoader().parent)!!
        } finally { parcel.recycle() }
    }

    @Test fun unreadableExtrasDoNotCrash() {
        val broken = received(Bundle().apply {
            putCharSequence(Notification.EXTRA_TEXT, "still readable")
            for (key in listOf(Notification.EXTRA_TITLE, Notification.EXTRA_BIG_TEXT, Notification.EXTRA_MESSAGES,
                Notification.EXTRA_MEDIA_SESSION)) putParcelable(key, ForeignParcelable())
        })
        assertEquals("", NotificationText.title(broken))
        NotificationText.text(broken) // Android 12 and earlier may lose every field
        assertEquals(0L, NotificationText.messageTime(broken))
        NotificationText.hasMediaSession(broken)
        // Wrong types and missing fields
        val wrong = received(Bundle().apply { putInt(Notification.EXTRA_TITLE, 5); putLong(Notification.EXTRA_MESSAGES, 1) })
        assertEquals("", NotificationText.title(wrong))
        assertEquals("", NotificationText.text(Bundle()))
        assertEquals(0L, NotificationText.messageTime(wrong))
    }

    @Test fun hugeTextIsStoredAndReadBack() = runBlocking {
        val extras = Bundle().apply {
            putCharSequence(Notification.EXTRA_TITLE, "🔔".repeat(2_000_000))
            putCharSequence(Notification.EXTRA_BIG_TEXT, "ї".repeat(3_000_000))
        }
        val db = Room.databaseBuilder(base, Db::class.java, "robust_huge").build()
        try {
            db.notifDao().insert(NotifRecord(pkg = "qa", appLabel = "QA", title = NotificationText.title(extras),
                text = NotificationText.text(extras), postedAt = 1, verdict = Action.ALLOW, verdictSource = "ML? · QA"))
            val row = db.notifDao().allRecords().single()
            assertTrue(row.text.startsWith("їїї"))
            assertFalse("Cut in the middle of an emoji", row.title.last().isHighSurrogate())
        } finally { db.close(); base.deleteDatabase("robust_huge") }
    }

    @Test fun damagedBackupsAreRejected() = runBlocking {
        val prefs = sandbox.getSharedPreferences("sonara", 0)
        val source = memory()
        val file = File(sandbox.filesDir, "copy.json")
        val broken = File(sandbox.filesDir, "broken.json")
        val key = "synthetic password".toCharArray()
        try {
            prefs.edit().clear().putInt("nightStart", 100).commit()
            source.ruleDao().insertCallRule(CallRule(pattern = "123", action = Action.BLOCK))
            source.notifDao().insertAll((1..50).map { NotifRecord(pkg = "qa", appLabel = "QA", title = "t$it", text = "text",
                postedAt = it.toLong(), verdict = Action.ALLOW, verdictSource = "ML? · QA") })
            assertTrue(DataIO.export(sandbox, Uri.fromFile(file), true, true, db = source))
            val plain = file.readBytes()
            for (part in 0..20) {
                broken.writeBytes(plain.copyOf(plain.size * part / 21))
                assertNull("Cut at $part/21", DataIO.inspect(sandbox, Uri.fromFile(broken)))
            }
            // Change one letter or digit inside the data
            val spots = plain.indices.filter { plain[it].toInt().toChar().isLetterOrDigit() }
            for (i in spots.indices step spots.size / 40) {
                val copy = plain.clone()
                copy[spots[i]] = if (copy[spots[i]] == 'x'.code.toByte()) 'y'.code.toByte() else 'x'.code.toByte()
                broken.writeBytes(copy)
                DataIO.inspect(sandbox, Uri.fromFile(broken))?.use { fail("Accepted a change at ${spots[i]}") }
            }
            assertTrue(DataIO.export(sandbox, Uri.fromFile(file), true, true, db = source, password = key))
            val locked = file.readBytes()
            for (size in listOf(0, 7, 20, 34, 36, locked.size / 2, locked.size - 1)) {
                broken.writeBytes(locked.copyOf(size))
                assertNull("Cut to $size", DataIO.inspect(sandbox, Uri.fromFile(broken), key))
            }
            assertEquals("Rejected files must not change settings", 100, prefs.getInt("nightStart", 0))
            assertTrue(base.cacheDir.listFiles().orEmpty().none { it.name.startsWith("restore-") })
        } finally {
            prefs.edit().clear().commit()
            sandbox.filesDir.deleteRecursively()
            source.close()
        }
    }

    @Test fun missingToneDoesNotBlockTheBackup() = runBlocking {
        val prefs = sandbox.getSharedPreferences("sonara", 0)
        val source = memory()
        val file = File(sandbox.filesDir, "copy.json")
        try {
            prefs.edit().clear().putInt("nightStart", 77)
                .putString("notifSoundUri", Uri.fromFile(File(sandbox.filesDir, "sounds/gone.mp3")).toString()).commit()
            assertTrue(DataIO.export(sandbox, Uri.fromFile(file), true, true, db = source))
            checkNotNull(DataIO.inspect(sandbox, Uri.fromFile(file))).use {
                assertEquals(0, it.melodies)
                assertNotNull(DataIO.restore(sandbox, it, source))
            }
            assertEquals(77, prefs.getInt("nightStart", 0))
            assertEquals("", prefs.getString("notifSoundUri", ""))
        } finally {
            prefs.edit().clear().commit()
            sandbox.filesDir.deleteRecursively()
            source.close()
        }
    }

    @Test fun nightChoiceIsNotPartOfTheBackup() = runBlocking {
        val prefs = sandbox.getSharedPreferences("sonara", 0)
        val source = memory()
        val file = File(sandbox.filesDir, "copy.json")
        try {
            val until = System.currentTimeMillis() + 3_600_000
            prefs.edit().clear().putLong("nightOverrideUntil", until).putString("nightOverrideMode", "BOTH").commit()
            assertTrue(DataIO.export(sandbox, Uri.fromFile(file), false, true, db = source))
            assertFalse(file.readText().contains("nightOverride"))
            // Files of earlier versions contain the time without the mode
            BackupSettings(sandbox).prepare(org.json.JSONObject().put("nightOverrideUntil", until), emptyList()).commit()
            assertFalse(prefs.contains("nightOverrideUntil") || prefs.contains("nightOverrideMode"))
        } finally {
            prefs.edit().clear().commit()
            sandbox.filesDir.deleteRecursively()
            source.close()
        }
    }

    @Test fun upgradeFromVersion5KeepsTheArchive() = runBlocking {
        val name = "robust_upgrade"
        base.deleteDatabase(name)
        val rows = (1L..3000L).map { NotifRecord(it, "qa", "QA", "t$it", "text", it % 100, Action.ALLOW, "ML? · QA",
            userLabel = if (it % 10 == 0L) Action.SILENCE else null) }
        Room.databaseBuilder(base, Db::class.java, name).build().apply { notifDao().insertAll(rows); close() }
        android.database.sqlite.SQLiteDatabase.openDatabase(base.getDatabasePath(name).path, null, 0).use {
            it.execSQL("DROP INDEX index_notif_postedAt")
            it.execSQL("ALTER TABLE notif DROP COLUMN background")
            it.execSQL("UPDATE room_master_table SET identity_hash = 'version5'")
            it.version = 5
        }
        // Room compares the migrated schema with the expected one and throws if they differ.
        val db = Room.databaseBuilder(base, Db::class.java, name).addMigrations(Db.MIGRATION_5_6, Db.MIGRATION_6_7).build()
        try {
            assertEquals(7, db.openHelper.writableDatabase.version)
            assertEquals(rows, db.notifDao().allRecords().sortedBy { it.id })
        } finally { db.close(); base.deleteDatabase(name) }
    }

    @Test fun parallelWritesAndReadsKeepEveryRow() = runBlocking {
        val db = Room.databaseBuilder(base, Db::class.java, "robust_parallel").build()
        try {
            (0 until 20).map { worker ->
                async(Dispatchers.IO) {
                    repeat(50) {
                        db.notifDao().insert(NotifRecord(pkg = "qa$worker", appLabel = "QA", title = "$it", text = "x",
                            postedAt = it.toLong(), verdict = Action.ALLOW, verdictSource = "ML? · QA"))
                        if (it % 10 == 0) db.notifDao().allRecords()
                    }
                }
            }.awaitAll()
            assertEquals(1000, db.notifDao().allRecords().size)
        } finally { db.close(); base.deleteDatabase("robust_parallel") }
    }
}
