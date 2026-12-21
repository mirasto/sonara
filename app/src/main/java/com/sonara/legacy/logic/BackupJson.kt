package com.sonara.legacy.logic

import android.util.Base64
import android.util.JsonReader
import android.util.JsonToken
import android.util.JsonWriter
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest

/** Flat data rows and streamed Base64 chunks keep audio out of the JSON object tree. */
internal object BackupJson {
    private val tables = listOf("appRules", "senderRules", "callRules", "records")

    private fun hash(data: JSONObject, files: List<File>): String {
        val digest = MessageDigest.getInstance("SHA-256")
        fun add(value: String) {
            digest.update(value.toByteArray())
            digest.update(0.toByte())
        }
        add(data.getString("app"))
        add(data.getInt("version").toString())
        add(data.getLong("exportedAt").toString())
        add(data.optJSONObject("settings")?.toString().orEmpty())
        for (table in tables) {
            val rows = data.getJSONArray(table)
            add(rows.length().toString())
            for (i in 0 until rows.length()) add(rows.getJSONObject(i).toString())
        }
        val buffer = ByteArray(65536)
        for (file in files) {
            add(file.name)
            add(file.length().toString())
            file.inputStream().use { stream ->
                while (true) {
                    val n = stream.read(buffer)
                    if (n < 0) break
                    digest.update(buffer, 0, n)
                }
            }
        }
        return Base64.encodeToString(digest.digest(), Base64.NO_WRAP)
    }

    private fun JsonWriter.row(obj: JSONObject) {
        beginObject()
        for (key in obj.keys()) {
            name(key)
            when (val v = obj.get(key)) {
                is Boolean -> value(v)
                is Number -> value(JSONObject.numberToString(v).toLongOrNull() ?: v)
                is String -> value(v)
                else -> nullValue()
            }
        }
        endObject()
    }

    fun write(out: OutputStream, data: JSONObject, files: List<File>) {
        val checksum = hash(data, files)
        JsonWriter(out.bufferedWriter()).use { writer ->
            writer.beginObject()
            writer.name("app").value(data.getString("app"))
            writer.name("version").value(data.getLong("version"))
            writer.name("exportedAt").value(data.getLong("exportedAt"))
            data.optJSONObject("settings")?.let { writer.name("settings").row(it) }
            for (table in tables) {
                writer.name(table).beginArray()
                val rows = data.getJSONArray(table)
                for (i in 0 until rows.length()) writer.row(rows.getJSONObject(i))
                writer.endArray()
            }
            writer.name("audio").beginArray()
            val buffer = ByteArray(48 * 1024)
            for (file in files) {
                writer.beginObject().name("name").value(file.name).name("base64").beginArray()
                file.inputStream().use { input ->
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        writer.value(Base64.encodeToString(buffer, 0, n, Base64.NO_WRAP))
                    }
                }
                writer.endArray().endObject()
            }
            writer.endArray().name("sha256").value(checksum).endObject()
        }
    }

    private fun JsonReader.row(): JSONObject {
        val obj = JSONObject()
        beginObject()
        while (hasNext()) {
            val key = nextName()
            require(!obj.has(key))
            when (peek()) {
                JsonToken.BOOLEAN -> obj.put(key, nextBoolean())
                JsonToken.STRING -> obj.put(key, nextString())
                JsonToken.NUMBER -> {
                    val number = nextString()
                    obj.put(key, number.toLongOrNull() ?: number.toDouble())
                }
                JsonToken.NULL -> { nextNull(); obj.put(key, JSONObject.NULL) }
                else -> error("Invalid value")
            }
        }
        endObject()
        return obj
    }

    fun read(input: InputStream, dir: File, files: MutableList<File>): JSONObject {
        val data = JSONObject()
        JsonReader(input.bufferedReader()).use { reader ->
            reader.beginObject()
            val seen = mutableSetOf<String>()
            while (reader.hasNext()) {
                val key = reader.nextName()
                require(seen.add(key))
                when (key) {
                    "app", "sha256" -> data.put(key, reader.nextString())
                    "version", "exportedAt" -> data.put(key, reader.nextLong())
                    "settings" -> data.put(key, reader.row())
                    in tables -> {
                        reader.beginArray()
                        val rows = JSONArray()
                        while (reader.hasNext()) rows.put(reader.row())
                        reader.endArray()
                        data.put(key, rows)
                    }
                    "audio" -> {
                        reader.beginArray()
                        while (reader.hasNext()) {
                            reader.beginObject()
                            require(reader.nextName() == "name")
                            val name = reader.nextString()
                            require(name.isNotBlank() && name !in setOf(".", "..") && File(name).name == name)
                            val folder = File(dir, files.size.toString()).apply { check(mkdirs()) }
                            val file = File(folder, name)
                            require(reader.nextName() == "base64")
                            reader.beginArray()
                            file.outputStream().buffered().use { out ->
                                while (reader.hasNext()) {
                                    val chunk = reader.nextString()
                                    require(chunk.length <= 65536)
                                    out.write(Base64.decode(chunk, Base64.NO_WRAP))
                                }
                            }
                            reader.endArray()
                            reader.endObject()
                            require(file.length() > 0)
                            files.add(file)
                        }
                        reader.endArray()
                    }
                    else -> reader.skipValue()
                }
            }
            reader.endObject()
            require(reader.peek() == JsonToken.END_DOCUMENT)
        }
        when (data.getString("app")) {
            "sonara_legacy" -> require(data.optInt("version", 1) == 1 && files.isEmpty() && !data.has("settings") &&
                tables.any { data.has(it) })
            "sonara" -> require(data.getLong("version") in 2L..3L && hash(data, files) == data.getString("sha256"))
            else -> error("Unsupported format")
        }
        return data
    }
}
