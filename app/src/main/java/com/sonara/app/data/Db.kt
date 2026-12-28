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
    version = 7,
    exportSchema = false,
)
abstract class Db : RoomDatabase() {
    abstract fun notifDao(): NotifDao
    abstract fun ruleDao(): RuleDao
    abstract fun bayesDao(): BayesDao

    companion object {
        @Volatile private var instance: Db? = null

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

        internal val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE notif ADD COLUMN outcome TEXT")
            }
        }

        /** Restored rows have new ids, so lists are ordered by time. The index keeps that fast. */
        internal val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE INDEX IF NOT EXISTS index_notif_postedAt ON notif (postedAt)")
            }
        }

        internal val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE notif ADD COLUMN background INTEGER NOT NULL DEFAULT 0")
            }
        }

        fun get(context: Context): Db = instance ?: synchronized(this) {
            instance ?: build(context.applicationContext).also { instance = it }
        }

        private fun build(context: Context): Db {
            val encryption = DbEncryption(context)
            val builder =
                if (encryption.prepare()) {
                    DbEncryption.loadLibrary()
                    Room.databaseBuilder(context, Db::class.java, encryption.encryptedName)
                        .openHelperFactory(SupportOpenHelperFactory(encryption.vault.load()))
                } else {
                    Room.databaseBuilder(context, Db::class.java, encryption.plainName)
                }
            return builder.addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6,
                MIGRATION_6_7).build()
        }
    }
}
