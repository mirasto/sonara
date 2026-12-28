package com.sonara.app.logic

import com.sonara.app.choose
import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import java.io.File
import java.util.UUID
import java.security.MessageDigest
import com.sonara.app.data.AppRule
import com.sonara.app.data.CallRule
import com.sonara.app.data.Db
import com.sonara.app.data.NotifRecord
import com.sonara.app.data.SenderRule
import com.sonara.app.ml.Ml
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** Transfer rules, settings and history as JSON, optionally password protected, via the Storage Access Framework. */
object DataIO {

    suspend fun export(
        context: Context, uri: Uri, includeFullArchive: Boolean, settings: Boolean,
        rules: Boolean = true, includeLabels: Boolean = true, db: Db = Db.get(context),
        password: CharArray? = null,
    ): Boolean =
        withContext(Dispatchers.IO) {
            try {
                val root = JSONObject()
                val audio = mutableListOf<File>()
                if (settings) root.put("settings", BackupSettings(context).snapshot(audio))
                root.put("app", "sonara")
                root.put("version", 3)
                root.put("exportedAt", System.currentTimeMillis())

                root.put("appRules", JSONArray().apply {
                    if (rules) db.ruleDao().appRulesSnapshot().forEach {
                        put(JSONObject()
                            .put("pkg", it.pkg).put("appLabel", it.appLabel)
                            .put("action", it.action).put("hits", it.hits))
                    }
                })
                root.put("senderRules", JSONArray().apply {
                    if (rules) db.ruleDao().senderRulesSnapshot().forEach {
                        put(JSONObject()
                            .put("pkg", it.pkg ?: JSONObject.NULL).put("pattern", it.pattern)
                            .put("contentMode", it.contentMode).put("titleFilter", it.titleFilter)
                            .put("inText", it.inText).put("action", it.action).put("hits", it.hits))
                    }
                })
                root.put("callRules", JSONArray().apply {
                    if (rules) db.ruleDao().callRulesSnapshot().forEach {
                        put(JSONObject()
                            .put("pattern", it.pattern).put("action", it.action).put("hits", it.hits))
                    }
                })

                val records =
                    if (includeFullArchive) db.notifDao().allRecords()
                    else if (includeLabels) db.notifDao().labeled() else emptyList()
                root.put("records", JSONArray().apply {
                    records.forEach {
                        put(JSONObject()
                            .put("pkg", it.pkg).put("appLabel", it.appLabel)
                            .put("title", it.title).put("text", it.text)
                            .put("postedAt", it.postedAt).put("verdict", it.verdict)
                            .put("verdictSource", it.verdictSource)
                            .put("outcome", it.outcome)
                            .put("background", it.background)
                            .put("userLabel", it.userLabel ?: JSONObject.NULL)
                            .put("isCall", it.isCall))
                    }
                })

                context.contentResolver.openOutputStream(uri, "wt")?.use { out ->
                    BackupJson.write(if (password == null) out else BackupCrypto.encrypt(out, password), root, audio)
                } ?: return@withContext false
                true
            } catch (_: Exception) {
                false
            }
        }

    data class ImportResult(val rules: Int, val records: Int, val restoredLabels: Int = 0)

    class Preview internal constructor(
        internal val root: JSONObject,
        internal val folder: File,
        internal val files: List<File>,
    ) : java.io.Closeable {
        val rules = listOf("appRules", "senderRules", "callRules").sumOf { root.optJSONArray(it)?.length() ?: 0 }
        val records = root.optJSONArray("records")?.length() ?: 0
        val labels = (0 until records).count { !root.getJSONArray("records").getJSONObject(it).isNull("userLabel") }
        val hasSettings = root.has("settings")
        val melodies = files.size
        override fun close() { folder.deleteRecursively() }
    }

    /** True for a backup that needs a password. Backups from earlier versions are plain JSON. */
    suspend fun isProtected(context: Context, uri: Uri): Boolean = withContext(Dispatchers.IO) {
        try {
            context.contentResolver.openInputStream(uri)?.use(BackupCrypto::isProtected) ?: false
        } catch (_: Exception) {
            false
        }
    }

    /** Returns null if the file is damaged or [password] is wrong. */
    suspend fun inspect(context: Context, uri: Uri, password: CharArray? = null): Preview? = withContext(Dispatchers.IO) {
        val stage = File(context.cacheDir, "restore-" + UUID.randomUUID())
        try {
            val files = mutableListOf<File>()
            val root = requireNotNull(context.contentResolver.openInputStream(uri)).use {
                BackupJson.read(if (password == null) it else BackupCrypto.decrypt(it, password), stage, files)
            }
            root.optJSONObject("settings")?.let { BackupSettings(context).prepare(it, files) }
            val actions = setOf("ALLOW", "SILENCE", "BLOCK")
            for (key in listOf("appRules", "senderRules", "callRules", "records")) {
                val rows = root.optJSONArray(key) ?: continue
                for (i in 0 until rows.length()) {
                    val row = rows.getJSONObject(i)
                    when (key) {
                        "records" -> {
                            row.getString("pkg")
                            row.getLong("postedAt")
                            require(row.isNull("userLabel") || row.getString("userLabel") in actions)
                        }
                        "appRules" -> require(row.getString("pkg").isNotBlank() &&
                            row.getString("action") in actions + "ML")
                        "senderRules" -> {
                            val rule = parseSender(row)
                            require(rule.action in actions && rule.validCondition())
                            require(rule.contentMode == null || root.optInt("version") >= 3)
                        }
                        else -> require(row.getString("pattern").isNotBlank() &&
                            row.getString("action") in actions)
                    }
                }
            }
            Preview(root, stage, files)
        } catch (_: Exception) {
            stage.deleteRecursively()
            null
        }
    }

    private fun parseSender(o: JSONObject) = SenderRule(
        pkg = if (o.isNull("pkg")) null else o.getString("pkg"),
        pattern = o.getString("pattern"), inText = o.optBoolean("inText", false),
        action = o.getString("action"), hits = o.optLong("hits", 0),
        contentMode = if (o.isNull("contentMode")) null else o.getString("contentMode"),
        titleFilter = if (o.isNull("titleFilter")) null else o.getString("titleFilter"),
    )

    suspend fun restore(context: Context, preview: Preview, db: Db = Db.get(context)): ImportResult? =
        withContext(Dispatchers.IO) {
            val root = preview.root
            val created = mutableListOf<File>()
            try {
                val files = preview.files.map { file ->
                    val digest = MessageDigest.getInstance("SHA-256")
                    file.inputStream().use { input ->
                        val buffer = ByteArray(65536)
                        while (true) {
                            val n = input.read(buffer)
                            if (n < 0) break
                            digest.update(buffer, 0, n)
                        }
                    }
                    val id = digest.digest().joinToString("") { "%02x".format(it) }
                    val target = File(context.filesDir, "sounds/imported/$id/${file.name}")
                    if (!target.exists()) {
                        created.add(target)
                        file.copyTo(target)
                    }
                    check(target.length() == file.length())
                    target
                }
                val editor = root.optJSONObject("settings")?.let { BackupSettings(context).prepare(it, files) }
                db.withTransaction {
                    val result = merge(db, root)
                    if (result.records > 0 || result.restoredLabels > 0) Ml.rebuild(db)
                    if (editor != null) check(editor.commit())
                    result
                }.also { com.sonara.app.service.SoundLevel.refresh(context) }
            } catch (_: Exception) {
                created.forEach { it.delete() }
                null
            }
        }

    private suspend fun merge(db: Db, root: JSONObject): ImportResult {
        var rules = 0

        val appRules = root.optJSONArray("appRules") ?: JSONArray()
        for (i in 0 until appRules.length()) {
            val o = appRules.getJSONObject(i)
            db.ruleDao().upsertAppRule(
                AppRule(
                    pkg = o.getString("pkg"),
                    appLabel = o.optString("appLabel", o.getString("pkg")),
                    action = o.getString("action"),
                    hits = o.optLong("hits", 0),
                )
            )
            rules++
        }

        fun SenderRule.identity() = copy(id = 0, hits = 0)
        val existingSender = db.ruleDao().senderRulesSnapshot().mapTo(hashSetOf()) { it.identity() }
        val senderRules = root.optJSONArray("senderRules") ?: JSONArray()
        for (i in 0 until senderRules.length()) {
            val o = senderRules.getJSONObject(i)
            val rule = parseSender(o)
            if (existingSender.add(rule.identity())) {
                db.ruleDao().insertSenderRule(rule)
                rules++
            }
        }

        val existingCall = db.ruleDao().callRulesSnapshot()
            .map { it.pattern to it.action }.toMutableSet()
        val callRules = root.optJSONArray("callRules") ?: JSONArray()
        for (i in 0 until callRules.length()) {
            val o = callRules.getJSONObject(i)
            val rule = CallRule(
                pattern = o.getString("pattern"),
                action = o.getString("action"), hits = o.optLong("hits", 0),
            )
            if (existingCall.add(rule.pattern to rule.action)) {
                db.ruleDao().insertCallRule(rule)
                rules++
            }
        }

        val records = root.optJSONArray("records") ?: JSONArray()
        val toInsert = ArrayList<NotifRecord>(records.length())
        for (i in 0 until records.length()) {
            val o = records.getJSONObject(i)
            toInsert.add(
                NotifRecord(
                    pkg = o.getString("pkg"),
                    appLabel = o.optString("appLabel", ""),
                    title = o.optString("title", ""),
                    text = o.optString("text", ""),
                    postedAt = o.optLong("postedAt", 0),
                    verdict = o.optString("verdict", "ALLOW"),
                    verdictSource = o.optString("verdictSource", choose("Імпорт", "Import")),
                    userLabel = if (o.isNull("userLabel")) null else o.getString("userLabel"),
                    isCall = o.optBoolean("isCall", false),
                    imported = true,
                    outcome = o.optString("outcome").ifEmpty { null },
                    background = o.optBoolean("background", false),
                )
            )
        }
        // A label is editable. Keep local corrections when restoring an older snapshot.
        fun NotifRecord.identity() = copy(id = 0, userLabel = null, correctedAfter = null, imported = false, outcome = null, background = false)
        val known = mutableMapOf<NotifRecord, NotifRecord>()
        if (toInsert.isNotEmpty()) db.notifDao().allRecords().forEach { known[it.identity()] = it }
        val incoming = linkedMapOf<NotifRecord, NotifRecord>()
        for (row in toInsert) {
            val key = row.identity()
            if (incoming[key]?.userLabel == null) incoming[key] = row
        }
        val unique = mutableListOf<NotifRecord>()
        var restoredLabels = 0
        for ((key, row) in incoming) {
            val local = known[key]
            if (local == null) unique.add(row)
            else if (local.userLabel == null && row.userLabel != null) {
                db.notifDao().setLabel(local.id, row.userLabel)
                restoredLabels++
            }
        }
        if (unique.isNotEmpty()) db.notifDao().insertAll(unique)
        return ImportResult(rules, unique.size, restoredLabels)
    }
}
