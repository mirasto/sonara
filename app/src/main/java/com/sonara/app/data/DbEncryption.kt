package com.sonara.app.data

import android.content.Context
import android.content.SharedPreferences
import java.io.File
import net.zetetic.database.DatabaseErrorHandler
import net.zetetic.database.sqlcipher.SQLiteDatabase

/**
 * Decides which database file to open and moves an unencrypted archive into an encrypted one.
 * Runs before the first connection, so no notification can be written during the move.
 */
class DbEncryption(
    private val context: Context,
    name: String = "sonara",
    private val sp: SharedPreferences = context.getSharedPreferences("sonara", Context.MODE_PRIVATE),
    val vault: KeyVault = KeyVault(context, name),
) {
    val plainName = "$name.db"
    val encryptedName = "${name}_enc.db"
    val lostName = "${name}_lost.db"

    /**
     * Returns true if the encrypted database should be opened. The plain file is deleted only after
     * its encrypted copy has been verified. On failure it stays in use until the next start.
     */
    fun prepare(): Boolean {
        val plain = context.getDatabasePath(plainName)
        val encrypted = context.getDatabasePath(encryptedName)
        if (encrypted.exists() && (sp.getBoolean(FLAG, false) || !plain.exists())) {
            if (!vault.isLost()) {
                sp.edit().putBoolean(FLAG, true).commit()
                if (plain.exists()) context.deleteDatabase(plainName)
                return true
            }
            setAside(encrypted)
        }
        return try {
            context.deleteDatabase(encryptedName)
            vault.create()
            if (plain.exists()) copy(plain, encrypted)
            check(sp.edit().putBoolean(FLAG, true).commit())
            context.deleteDatabase(plainName)
            true
        } catch (_: Exception) {
            context.deleteDatabase(encryptedName)
            false
        }
    }

    /** Without its key the file is unreadable. Keep it, but let Sonara start with a new archive. */
    private fun setAside(encrypted: File) {
        context.deleteDatabase(lostName)
        check(encrypted.renameTo(context.getDatabasePath(lostName)))
        sp.edit().putBoolean(LOST, true).commit()
    }

    private fun copy(plain: File, target: File) {
        loadLibrary()
        // Read the key back from Keystore to prove that it can open the copy later.
        val expected = open(target, vault.load()).use { db ->
            db.execSQL("ATTACH DATABASE ? AS source KEY ''", arrayOf<Any>(plain.path))
            db.rawExecSQL("SELECT sqlcipher_export('main', 'source')")
            db.version = db.number("PRAGMA source.user_version").toInt()
            val counts = db.counts("source")
            db.execSQL("DETACH DATABASE source")
            counts
        }
        open(target, vault.load()).use { db ->
            check(db.counts("main") == expected)
            db.rawQuery("PRAGMA cipher_integrity_check", emptyArray<String>()).use { check(!it.moveToFirst()) }
            db.rawQuery("PRAGMA quick_check", emptyArray<String>()).use { check(it.moveToFirst() && it.getString(0) == "ok") }
        }
    }

    // The library's default handler deletes a file that it cannot read.
    private fun open(file: File, key: ByteArray) =
        SQLiteDatabase.openOrCreateDatabase(file, key, null, DatabaseErrorHandler { })

    private fun SQLiteDatabase.number(sql: String) =
        rawQuery(sql, emptyArray<String>()).use { check(it.moveToFirst()); it.getLong(0) }

    private fun SQLiteDatabase.counts(schema: String): Map<String, Long> {
        val tables = rawQuery("SELECT name FROM $schema.sqlite_master WHERE type = 'table'", emptyArray<String>()).use {
            buildList { while (it.moveToNext()) add(it.getString(0)) }
        }
        return tables.associateWith { number("SELECT COUNT(*) FROM $schema.\"$it\"") }
    }

    companion object {
        const val FLAG = "dbEncrypted"
        const val LOST = "archiveLost"

        private val library by lazy { System.loadLibrary("sqlcipher") }
        fun loadLibrary() = library
    }
}
