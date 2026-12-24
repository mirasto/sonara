package com.sonara.app.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.sonara.app.data.Prefs
import com.sonara.app.logic.Modes

/** Quick mode actions in the status notification. */
class QuickModeReceiver : BroadcastReceiver() {
    companion object {
        const val ACTION_QUIET_OFF = "com.sonara.app.QUIET_OFF"
        const val ACTION_RESTORE_STATUS = "com.sonara.app.RESTORE_STATUS"
        const val ACTION_PREFIX = "com.sonara.app.QUICK_MODE."
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == ACTION_RESTORE_STATUS) {
            Sounder.hideStatus(context) // Forget the swiped note so it is posted again
            Sounder.showStatus(context)
            return
        }
        if (intent.action == ACTION_QUIET_OFF) {
            Prefs.get(context).quietMode = false
            Dnd.apply(context)
            Sounder.showStatus(context)
            NotifierListener.requestSweep()
            return
        }
        val mode = intent.getStringExtra("mode") ?: return
        if (mode !in Modes.choices) return
        // A manual selection at night lasts until the night interval ends.
        Modes.applyManual(Prefs.get(context), mode)
        Sounder.showStatus(context) // Refresh the highlighted mode
    }
}
