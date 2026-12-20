package com.sonara.legacy.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.sonara.legacy.data.Prefs
import com.sonara.legacy.logic.Modes

/** Quick mode actions in the status notification. */
class QuickModeReceiver : BroadcastReceiver() {
    companion object {
        const val ACTION_PREFIX = "com.sonara.legacy.QUICK_MODE."
    }

    override fun onReceive(context: Context, intent: Intent) {
        val mode = intent.getStringExtra("mode") ?: return
        if (mode !in setOf(Modes.NORMAL, Modes.VIBRATE, Modes.SILENT)) return
        // A manual selection at night lasts until the night interval ends.
        Modes.applyManual(Prefs.get(context), mode)
        Sounder.showStatus(context) // Refresh the highlighted mode
    }
}
