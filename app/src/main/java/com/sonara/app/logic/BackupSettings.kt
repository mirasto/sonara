package com.sonara.app.logic

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import java.io.File
import org.json.JSONObject

/** Only allow typed, portable values. Device credentials and encryption stay local. */
internal class BackupSettings(private val context: Context) {
    private val prefs = context.getSharedPreferences("sonara", Context.MODE_PRIVATE)
    private val flags = setOf("showRules", "enabled", "logCalls",
        "nightEnabled", "nightCallsWhitelistOnly", "homeToday", "homeLabels", "homeRecent", "hideBackground", "groupApps")
    private val options = mapOf(
        "callAlertMode" to setOf("SOUND", "VIBRATE", "BOTH"),
        "notifAlertMode" to setOf("SOUND", "VIBRATE", "BOTH"),
        "callMode" to setOf("ALL", "WHITELIST"),
        "theme" to setOf("light", "dark", "system"),
        "quickMode" to setOf("NORMAL", "VIBRATE", "SILENT"),
        "nightMode" to setOf("VIBRATE", "SILENT"),
    )
    private fun sound(key: String) = key in setOf("callRingUri", "notifSoundUri") ||
        key.matches(Regex("appSound\\.[a-zA-Z0-9_.]+"))

    private fun portable(key: String) = key in flags || key in options || sound(key) ||
        key in setOf("mlThreshold", "mlQuiet", "mlBlock", "nightStart", "nightEnd", "autoPruneDays")

    fun snapshot(audio: MutableList<File>): JSONObject = JSONObject().apply {
        for ((key, value) in prefs.all) {
            if (!portable(key)) continue
            if (sound(key) && value is String && value.startsWith("file:")) {
                val file = File(requireNotNull(Uri.parse(value).path)).canonicalFile
                // Without its file the setting already means the default sound. The rest is still worth saving.
                if (!file.isFile || file.length() == 0L) continue
                require(listOf("app-sounds", "sounds").any {
                    file.startsWith(File(context.filesDir, it).canonicalFile)
                })
                if (file !in audio) audio.add(file)
                put(key, "audio:${audio.indexOf(file)}")
            } else put(key, value)
        }
    }

    fun prepare(values: JSONObject, files: List<File>): SharedPreferences.Editor {
        val edit = prefs.edit()
        // Reset absent scalar values to the exporter's defaults, preserving unrelated app tones.
        prefs.all.keys.filter { portable(it) && !it.startsWith("appSound.") }.forEach { edit.remove(it) }
        // A mode chosen for one night belongs to that night, not to a backup.
        edit.remove("nightOverrideUntil").remove("nightOverrideMode")
        for (key in values.keys()) {
            // Older exports can contain retired sound and ML controls.
            if (key in setOf("soundMode", "defaultAction", "mlEnabled", "dnd", "mlProtect", "ringInDnd",
                    "nightOverrideUntil")) continue
            require(portable(key))
            when {
                key in flags -> edit.putBoolean(key, values.getBoolean(key))
                key in options -> edit.putString(key, values.getString(key).also { require(it in options.getValue(key)) })
                key in setOf("mlThreshold", "mlQuiet", "mlBlock") -> edit.putFloat(key, values.getDouble(key).toFloat().also { require(it in 0f..1f) })
                sound(key) -> {
                    val raw = values.getString(key)
                    val uri = when {
                        raw.isEmpty() -> ""
                        raw.startsWith("audio:") -> Uri.fromFile(files[raw.substringAfter(':').toInt()]).toString()
                        else -> {
                            val parsed = Uri.parse(raw)
                            require(parsed.scheme == "content" && parsed.authority?.substringAfterLast('@') in setOf("media", "settings"))
                            raw
                        }
                    }
                    edit.putString(key, uri)
                }
                else -> edit.putInt(key, values.getInt(key).also {
                    require(if (key == "autoPruneDays") it in 0..3650 else it in 0..1439)
                })
            }
        }
        return edit
    }
}
