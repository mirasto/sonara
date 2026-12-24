package com.sonara.app.ui

import com.sonara.app.AppLanguage.string as appString
import com.sonara.app.R
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.sonara.app.service.Diagnostics
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun DiagnosticsSection() {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val prefs = remember { com.sonara.app.data.Prefs.get(context) }
    var enabled by remember { mutableStateOf(prefs.diagnosticsEnabled) }
    RowGroup {
        SwitchRow(appString(R.string.collect_diagnostics), enabled,
            detail = appString(if (enabled) R.string.collect_diagnostics_hint else R.string.collect_diagnostics_off)) {
            enabled = it; prefs.diagnosticsEnabled = it
        }
    }
    var snapshot by remember { mutableStateOf<Diagnostics.Snapshot?>(null) }
    var confirm by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(owner) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                val result = runCatching { Diagnostics.snapshot() }
                failed = result.isFailure
                snapshot = result.getOrNull()
                delay(5000)
            }
        }
    }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        val data = snapshot
        if (uri != null && data != null) scope.launch {
            val ok = Diagnostics.export(uri, data)
            Toast.makeText(context, if (ok) appString(R.string.report_saved) else appString(R.string.couldn_t_save_report), Toast.LENGTH_SHORT).show()
        }
    }
    val data = snapshot
    if (data == null) {
        Text(if (failed) appString(R.string.data_temporarily_unavailable) else appString(R.string.gathering_metrics))
        return
    }
    RowGroup {
        data.values.forEach { (label, value) ->
            // Both sides wrap: values such as dates can be long.
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 9.dp),
                Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                Text(label, Modifier.weight(1.6f), style = MaterialTheme.typography.titleSmall)
                Text(value, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary, textAlign = TextAlign.End)
            }
        }
    }
    Hint(appString(R.string.updates_every_seconds_counters_are_kept))
    SubTitle(appString(R.string.day_log_up_to_mb))
    listOf(appString(R.string.recent_errors) to data.errors, appString(R.string.recent_events) to data.events).forEach { (title, rows) ->
        SubTitle(title)
        SettingsGroup {
            if (rows.isEmpty()) Hint(appString(R.string.no_entries))
            rows.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
    }
    ButtonRow {
        MainButton(appString(R.string.export_report), Modifier.weight(1f)) { export.launch("Sonara_Diagnostics.txt") }
        PlainButton(appString(R.string.reset_diagnostics), Modifier.weight(1f)) { confirm = true }
    }
    Hint(appString(R.string.the_report_includes_event_times_and))
    if (confirm) AlertDialog(onDismissRequest = { confirm = false }, shape = MaterialTheme.shapes.large,
        title = { Text(appString(R.string.clear_the_log_and_counters)) },
        text = { Text(appString(R.string.your_notification_history_and_rules_will)) },
        confirmButton = { MainButton(appString(R.string.clear), danger = true) {
            confirm = false
            scope.launch {
                runCatching { Diagnostics.clear(); snapshot = Diagnostics.snapshot() }
                    .onFailure { Toast.makeText(context, appString(R.string.couldn_t_clear_log), Toast.LENGTH_SHORT).show() }
            }
        } },
        dismissButton = { PlainButton(appString(R.string.cancel)) { confirm = false } })
}
