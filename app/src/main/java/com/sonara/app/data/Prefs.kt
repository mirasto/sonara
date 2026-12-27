package com.sonara.app.data

import android.content.Context
import android.content.SharedPreferences

/** App settings backed by SharedPreferences. */
class Prefs(context: Context) {
    private val sp: SharedPreferences =
        context.applicationContext.getSharedPreferences("sonara", Context.MODE_PRIVATE)

    fun mutedUntil(pkg: String) = com.sonara.app.logic.Modes.validUntil(sp.getLong("muteUntil.$pkg", 0L))

    fun muteUntil(pkg: String, until: Long) {
        val key = "muteUntil.$pkg"
        if (until > 0) sp.edit().putLong(key, until).apply() else sp.edit().remove(key).apply()
    }

    var callsEnabled: Boolean
        get() = sp.getBoolean("callsEnabled", false)
        set(v) = sp.edit().putBoolean("callsEnabled", v).apply()

    var enabled: Boolean
        get() = sp.getBoolean("enabled", true)
        set(v) = sp.edit().putBoolean("enabled", v).apply()

    /** Keep all non-essential notifications hidden and silent until turned off. */
    var quietMode: Boolean
        get() = sp.getBoolean("quietMode", false)
        set(v) = sp.edit().putBoolean("quietMode", v).apply()

    var testNotifications: Boolean
        get() = sp.getBoolean("testNotifications", false)
        set(v) = sp.edit().putBoolean("testNotifications", v).apply()

    fun resetPredictionThresholds() {
        sp.edit().remove("mlThreshold").remove("mlQuiet").remove("mlBlock").apply()
    }

    var mlQuiet: Float
        get() = sp.getFloat("mlQuiet", maxOf(.85f, sp.getFloat("mlThreshold", .70f)))
        set(v) = sp.edit().putFloat("mlQuiet", v).apply()

    var mlBlock: Float
        get() = sp.getFloat("mlBlock", maxOf(.95f, sp.getFloat("mlThreshold", .70f)))
        set(v) = sp.edit().putFloat("mlBlock", v).apply()

    fun mlPolicy() = com.sonara.app.ml.MlPolicy(mlThreshold, mlQuiet, mlBlock)

    var mlThreshold: Float
        get() = sp.getFloat("mlThreshold", 0.70f)
        set(v) = sp.edit().putFloat("mlQuiet", mlQuiet).putFloat("mlBlock", mlBlock)
            .putFloat("mlThreshold", v).apply()

    /** Play the incoming ringtone while Do Not Disturb is active. */
    var callRingtone: Boolean
        get() = sp.getBoolean("callRingtone", false)
        set(v) = sp.edit().putBoolean("callRingtone", v).apply()

    /** Until 1.2.3 the ringtone worked only while call filtering was on. Keep that choice once. */
    fun migrateCallRingtone() {
        if (!sp.contains("callRingtone")) callRingtone = callsEnabled && sp.getBoolean("ringInDnd", true)
    }

    /** Collect local event counters and the diagnostic log. */
    var diagnosticsEnabled: Boolean
        get() = sp.getBoolean("diagnosticsEnabled", true)
        set(v) = sp.edit().putBoolean("diagnosticsEnabled", v).apply()

    /** Call alert mode. */
    var callAlertMode: String
        get() = sp.getString("callAlertMode", "BOTH")!!
        set(v) = sp.edit().putString("callAlertMode", v).apply()

    /** Call tone URI. Blank selects the system default. */
    var callRingUri: String
        get() = sp.getString("callRingUri", "")!!
        set(v) = sp.edit().putString("callRingUri", v).apply()

    /** Notification alert mode. */
    var notifAlertMode: String
        get() = sp.getString("notifAlertMode", "BOTH")!!
        set(v) = sp.edit().putString("notifAlertMode", v).apply()

    /** Notification tone URI. Blank selects the system default. */
    fun appSound(pkg: String): String = sp.getString("appSound.$pkg", "").orEmpty()

    fun appSounds(): List<String> = sp.all.filterKeys { it.startsWith("appSound.") }.values.filterIsInstance<String>()

    fun setAppSound(pkg: String, uri: String) {
        sp.edit().putString("appSound.$pkg", uri.ifBlank { null }).apply()
    }

    var notifSoundUri: String
        get() = sp.getString("notifSoundUri", "")!!
        set(v) = sp.edit().putString("notifSoundUri", v).apply()

    /** Allow all except blocked callers, or allow listed callers only. */
    var callMode: String
        get() = sp.getString("callMode", "ALL")!!
        set(v) = sp.edit().putString("callMode", v).apply()

    var logCalls: Boolean
        get() = sp.getBoolean("logCalls", true)
        set(v) = sp.edit().putBoolean("logCalls", v).apply()

    /** Quick mode selected in the notification shade. */
    var quickMode: String
        get() = sp.getString("quickMode", "NORMAL")!!
        set(v) = sp.edit().putString("quickMode", v).apply()

    /** Switch modes on a schedule. */
    var nightEnabled: Boolean
        get() = sp.getBoolean("nightEnabled", false)
        set(v) = sp.edit().putBoolean("nightEnabled", v).apply()

    /** Start and end in minutes after midnight. */
    var nightStart: Int
        get() = sp.getInt("nightStart", 23 * 60)
        set(v) = sp.edit().putInt("nightStart", v).apply()

    var nightEnd: Int
        get() = sp.getInt("nightEnd", 8 * 60)
        set(v) = sp.edit().putInt("nightEnd", v).apply()

    /** Night mode uses vibration or silence. */
    var nightMode: String
        get() = sp.getString("nightMode", "SILENT")!!
        set(v) = sp.edit().putString("nightMode", v).apply()

    /** Time in milliseconds when the manual override expires. */
    var nightOverrideUntil: Long
        get() = com.sonara.app.logic.Modes.validUntil(sp.getLong("nightOverrideUntil", 0L))
        set(v) = sp.edit().putLong("nightOverrideUntil", v).apply()

    /** Mode chosen by hand for the current night. The daytime mode in [quickMode] stays unchanged. */
    var nightOverrideMode: String
        get() = sp.getString("nightOverrideMode", "")!!
        set(v) = sp.edit().putString("nightOverrideMode", v).apply()

    /** Only allow listed callers at night. */
    var nightCallsWhitelistOnly: Boolean
        get() = sp.getBoolean("nightCallsWhitelistOnly", false)
        set(v) = sp.edit().putBoolean("nightCallsWhitelistOnly", v).apply()

    /** Remove unlabeled items older than this many days. Zero disables cleanup. */
    var autoPruneDays: Int
        get() = sp.getInt("autoPruneDays", 0)
        set(v) = sp.edit().putInt("autoPruneDays", v).apply()

    /** The database is encrypted. [DbEncryption] sets this after moving the archive. */
    val dbEncrypted: Boolean
        get() = sp.getBoolean(DbEncryption.FLAG, false)

    /** The previous archive could not be opened because its key is gone. */
    var archiveLost: Boolean
        get() = sp.getBoolean(DbEncryption.LOST, false)
        set(v) = sp.edit().putBoolean(DbEncryption.LOST, v).apply()

    /** Require biometrics or a device credential. */
    var appLock: Boolean
        get() = sp.getBoolean("appLock", false)
        set(v) = sp.edit().putBoolean("appLock", v).apply()

    companion object {
        @Volatile private var instance: Prefs? = null
        fun get(context: Context): Prefs =
            instance ?: synchronized(this) { instance ?: Prefs(context).also { instance = it } }
    }
}
