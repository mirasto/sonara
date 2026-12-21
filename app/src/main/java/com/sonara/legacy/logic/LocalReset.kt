package com.sonara.legacy.logic

import android.content.Context
import androidx.room.withTransaction
import com.sonara.legacy.data.Db
import com.sonara.legacy.data.Prefs
import com.sonara.legacy.ml.Ml
import com.sonara.legacy.service.Diagnostics
import com.sonara.legacy.service.NotifierListener
import com.sonara.legacy.service.Sounder
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

object LocalReset {
    private val lock = Mutex()
    // Odd while resetting. Drop callbacks started before the reset.
    @Volatile var generation = 0L
        private set

    suspend fun run(context: Context) = withContext(NonCancellable + Dispatchers.IO) {
        lock.withLock {
            val app = context.applicationContext
            val db = Db.get(app)
            val prefs = Prefs.get(app)
            generation++
            try {
                Sounder.stopPreview()
                Sounder.stopRinging(app)
                db.withTransaction {
                    db.notifDao().clearAll()
                    db.ruleDao().apply {
                        clearApps()
                        clearSenders()
                        clearCalls()
                    }
                    Ml.rebuild(db)
                }
                RuleCache.clearAfterReset()
                // Encryption and authentication are independent of notification preferences.
                val editor = app.getSharedPreferences("sonara_legacy", 0).edit().clear()
                    .putBoolean("dbEncrypted", prefs.dbEncrypted)
                    .putBoolean("appLock", prefs.appLock)
                check(editor.commit())
                Diagnostics.clear()
                for (name in listOf("sounds", "app-sounds")) {
                    val directory = File(app.filesDir, name)
                    check(!directory.exists() || directory.deleteRecursively())
                }
                val manager = app.getSystemService(android.app.NotificationManager::class.java)
                manager.activeNotifications.filter { it.notification.channelId == Sounder.TEST_CHANNEL }
                    .forEach { manager.cancel(it.id) }
                NotifierListener.instance?.updateStatusNote()
            } finally {
                generation++
            }
        }
    }
}
