package com.sonara.app.ui

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.provider.CallLog.Calls
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.CallMade
import androidx.compose.material.icons.automirrored.outlined.CallMissed
import androidx.compose.material.icons.automirrored.outlined.CallReceived
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Contacts
import androidx.compose.material.icons.outlined.History
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import com.sonara.app.AppLanguage.string as appString
import com.sonara.app.R
import com.sonara.app.service.CallHistory
import com.sonara.app.service.RecentCall
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Fill the number form from the phone. [onPick] receives the number as the phone stores it, and the name. */
@Composable
internal fun NumberSources(onHistory: () -> Unit, onPick: (String, String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    fun failed(message: Int) = Toast.makeText(context, appString(message), Toast.LENGTH_LONG).show()
    val contact = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val uri = result.data?.data
        if (result.resultCode == Activity.RESULT_OK && uri != null) scope.launch {
            val picked = withContext(Dispatchers.IO) { runCatching { CallHistory.pickedContact(context, uri) }.getOrNull() }
            if (picked == null) failed(R.string.couldn_t_read_the_number) else onPick(picked.first, picked.second)
        }
    }
    // After repeated denials Android no longer shows the dialog, so open app settings instead.
    var denied by rememberSaveable { mutableStateOf(false) }
    var blocked by rememberSaveable { mutableStateOf(false) }
    val history = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        denied = !granted
        val activity = context.findActivity()
        blocked = !granted && activity != null && !androidx.core.app.ActivityCompat
            .shouldShowRequestPermissionRationale(activity, Manifest.permission.READ_CALL_LOG)
        if (granted) onHistory()
    }
    ButtonRow {
        SoftButton(appString(R.string.from_contacts), Modifier.weight(1f).testTag("number-from-contacts"), Icons.Outlined.Contacts) {
            try {
                contact.launch(Intent(Intent.ACTION_PICK, Phone.CONTENT_URI))
            } catch (_: ActivityNotFoundException) { failed(R.string.no_contacts_app) }
        }
        SoftButton(appString(R.string.from_call_history), Modifier.weight(1f).testTag("number-from-history"), Icons.Outlined.History) {
            when {
                CallHistory.granted(context) -> onHistory()
                blocked -> context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:${context.packageName}")))
                else -> history.launch(Manifest.permission.READ_CALL_LOG)
            }
        }
    }
    if (denied && !CallHistory.granted(context)) Hint(appString(if (blocked) R.string.call_history_blocked else R.string.call_history_denied))
}

/** Load the history each time the list opens. */
@Composable
internal fun HistoryPicker(onDismiss: () -> Unit, onPick: (RecentCall) -> Unit) {
    val context = LocalContext.current
    val calls by produceState<Result<List<RecentCall>>?>(null) {
        value = withContext(Dispatchers.IO) { runCatching { CallHistory.recent(context) } }
    }
    HistorySheet(calls, onDismiss, onPick)
}

/** A null [calls] means loading. */
@Composable
internal fun HistorySheet(calls: Result<List<RecentCall>>?, onDismiss: () -> Unit, onPick: (RecentCall) -> Unit) {
    val format = remember { SimpleDateFormat("dd.MM, HH:mm", Locale.ROOT) }
    Sheet(appString(R.string.call_history), onDismiss, appString(R.string.choose_a_number)) {
        val list = calls?.getOrNull()
        when {
            calls == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
            list == null -> Hint(appString(R.string.couldn_t_read_call_history))
            list.isEmpty() -> Hint(appString(R.string.call_history_empty))
            else -> RowGroup(color = MaterialTheme.colorScheme.surfaceVariant) {
                list.forEach { call ->
                    val time = format.format(Date(call.time))
                    ListRow(call.name.ifBlank { call.number }, Modifier.testTag("recent-call"),
                        detail = if (call.name.isBlank()) time else "${call.number} · $time",
                        icon = when (call.type) {
                            Calls.OUTGOING_TYPE -> Icons.AutoMirrored.Outlined.CallMade
                            Calls.MISSED_TYPE -> Icons.AutoMirrored.Outlined.CallMissed
                            Calls.REJECTED_TYPE, Calls.BLOCKED_TYPE -> Icons.Outlined.Block
                            else -> Icons.AutoMirrored.Outlined.CallReceived
                        }, tint = MaterialTheme.colorScheme.onSurfaceVariant, onClick = { onPick(call) })
                }
            }
        }
    }
}
