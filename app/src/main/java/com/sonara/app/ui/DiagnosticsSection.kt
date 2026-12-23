package com.sonara.app.ui

import com.sonara.app.AppLanguage.string as appString
import com.sonara.app.R
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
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
    SettingsGroup {
        SwitchRow(appString(R.string.collect_diagnostics), enabled) { enabled = it; prefs.diagnosticsEnabled = it }
        Hint(appString(if (enabled) R.string.collect_diagnostics_hint else R.string.collect_diagnostics_off))
    }
    RebuildModel()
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
    Text(appString(R.string.updates_every_seconds_counters_are_kept),
        style = MaterialTheme.typography.bodySmall)
    Surface(shape = MaterialTheme.shapes.medium) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            data.values.forEach { (label, value) ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(label, Modifier.weight(1.6f), style = MaterialTheme.typography.bodyMedium)
                    Text(value, Modifier.weight(1f), color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
    Text(appString(R.string.day_log_up_to_mb), style = MaterialTheme.typography.titleMedium)
    Text(appString(R.string.the_report_includes_event_times_and),
        style = MaterialTheme.typography.bodySmall)
    Button(onClick = { export.launch("Sonara_Diagnostics.txt") }) { Text(appString(R.string.export_report)) }
    androidx.compose.material3.FilledTonalButton(onClick = { confirm = true }) { Text(appString(R.string.reset_diagnostics)) }
    listOf(appString(R.string.recent_errors) to data.errors, appString(R.string.recent_events) to data.events).forEach { (title, rows) ->
        Text(title, style = MaterialTheme.typography.titleMedium)
        if (rows.isEmpty()) Text(appString(R.string.no_entries))
        rows.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
    }
    if (confirm) AlertDialog(onDismissRequest = { confirm = false },
        title = { Text(appString(R.string.clear_the_log_and_counters)) },
        text = { Text(appString(R.string.your_notification_history_and_rules_will)) },
        confirmButton = { androidx.compose.material3.FilledTonalButton(onClick = {
            confirm = false
            scope.launch {
                runCatching { Diagnostics.clear(); snapshot = Diagnostics.snapshot() }
                    .onFailure { Toast.makeText(context, appString(R.string.couldn_t_clear_log), Toast.LENGTH_SHORT).show() }
            }
        }) { Text(appString(R.string.clear)) } },
        dismissButton = { androidx.compose.material3.FilledTonalButton(onClick = { confirm = false }) { Text(appString(R.string.cancel)) } })
}
