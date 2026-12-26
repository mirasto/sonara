package com.sonara.app.service

import android.content.Context
import java.security.MessageDigest

/**
 * Remembers which notifications Sonara has snoozed, so they return after a restart or update.
 * Notification keys can contain personal data, so only their hashes are stored.
 */
internal class SnoozeStore(context: Context, private val now: () -> Long = System::currentTimeMillis) {
    private val sp = context.applicationContext.getSharedPreferences("snoozes", Context.MODE_PRIVATE)

    private fun id(key: String) = "k" + MessageDigest.getInstance("SHA-256").digest(key.toByteArray())
        .joinToString("") { "%02x".format(it) }

    fun add(key: String) = sp.edit().putLong(id(key), now()).apply()

    fun remove(key: String) {
        val id = id(key)
        if (sp.contains(id)) sp.edit().remove(id).apply()
    }

    operator fun contains(key: String) = sp.contains(id(key))

    /** Before the first [sync], notifications hidden by an older version may still be waiting. */
    fun isEmpty() = sp.getBoolean(ADOPTED, false) && sp.all.size <= 1

    /**
     * Forget entries that Android no longer holds. Versions up to 1.6.2 did not save their entries,
     * so take over [persistent] notifications once: Android does not offer to snooze those by hand.
     */
    fun sync(snoozed: List<String>, persistent: List<String>) {
        val edit = sp.edit()
        val held = snoozed.mapTo(mutableSetOf(), ::id)
        // A new snooze may not be in the list yet.
        val old = now() - 60_000
        for ((id, time) in sp.all) if (time is Long && time < old && id !in held) edit.remove(id)
        if (!sp.getBoolean(ADOPTED, false)) {
            persistent.forEach { edit.putLong(id(it), now()) }
            edit.putBoolean(ADOPTED, true)
        }
        edit.apply()
    }

    private companion object {
        const val ADOPTED = "adopted"
    }
}
