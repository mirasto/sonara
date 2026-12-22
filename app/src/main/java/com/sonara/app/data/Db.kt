package com.sonara.app.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory

@Database(
    entities = [NotifRecord::class, AppRule::class, SenderRule::class, CallRule::class, BayesToken::class],
    version = 4,
    exportSchema = false,
)
abstract class Db : RoomDatabase() {
    abstract fun notifDao(): NotifDao
    abstract fun ruleDao(): RuleDao
    abstract fun bayesDao(): BayesDao

    companion object {
        private const val PLAIN_NAME = "sonara.db"
        private const val ENC_NAME = "sonara_enc.db"

        @Volatile private var instance: Db? = null
        @Volatile private var cipherLoaded = false

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE app_rule ADD COLUMN hits INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE sender_rule ADD COLUMN hits INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE call_rule ADD COLUMN hits INTEGER NOT NULL DEFAULT 0")
            }
        }

        internal val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE sender_rule ADD COLUMN contentMode TEXT")
                db.execSQL("ALTER TABLE sender_rule ADD COLUMN titleFilter TEXT")
            }
        }

        internal val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE notif ADD COLUMN correctedAfter INTEGER")
                db.execSQL("ALTER TABLE notif ADD COLUMN imported INTEGER NOT NULL DEFAULT 0")
            }
        }

        fun get(context: Context): Db = instance ?: synchronized(this) {
            instance ?: build(context.applicationContext, Prefs.get(context).dbEncrypted).also { instance = it }
        }

        private fun build(context: Context, encrypted: Boolean): Db {
            val builder =
                if (encrypted) {
                    if (!cipherLoaded) {
                        System.loadLibrary("sqlcipher")
                        cipherLoaded = true
                    }
                    Room.databaseBuilder(context, Db::class.java, ENC_NAME)
                        .openHelperFactory(SupportOpenHelperFactory(KeyVault.dbPassphrase(context)))
                } else {
                    Room.databaseBuilder(context, Db::class.java, PLAIN_NAME)
                }
            return builder.addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4).build()
        }

        /**
         * Changing encryption copies data to a new database,
         * updates the setting and removes the old file. Run off the main thread.
         */
        suspend fun switchEncryption(context: Context, enable: Boolean): Boolean {
            val appCtx = context.applicationContext
            val prefs = Prefs.get(appCtx)
            if (prefs.dbEncrypted == enable) return true
            try {
                val src = get(appCtx)
                val notifs = src.notifDao().allRecords()
                val appRules = src.ruleDao().appRulesSnapshot()
                val senderRules = src.ruleDao().senderRulesSnapshot()
                val callRules = src.ruleDao().callRulesSnapshot()
                val bayes = src.bayesDao().all()

                // An interrupted migration can leave the target file behind.
                // Start clean to avoid duplicating rules without unique keys.
                val targetName = if (enable) ENC_NAME else PLAIN_NAME
                if (enable) runCatching { KeyVault.reset(appCtx) } // Use a fresh key for the new database
                appCtx.deleteDatabase(targetName)

                val dst = build(appCtx, enable)
                dst.notifDao().insertAll(notifs)
                for (r in appRules) dst.ruleDao().upsertAppRule(r)
                for (r in senderRules) dst.ruleDao().insertSenderRule(r.copy(id = 0))
                for (r in callRules) dst.ruleDao().insertCallRule(r.copy(id = 0))
                if (bayes.isNotEmpty()) dst.bayesDao().insertAll(bayes)

                synchronized(this) {
                    instance?.close()
                    prefs.dbEncrypted = enable
                    instance = dst
                }
                val oldName = if (enable) PLAIN_NAME else ENC_NAME
                appCtx.deleteDatabase(oldName)
                return true
            } catch (_: Exception) {
                return false
            }
        }
    }
}
