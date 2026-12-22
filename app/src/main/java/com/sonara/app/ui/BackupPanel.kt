package com.sonara.app.ui

import com.sonara.app.AppLanguage.string as appString
import com.sonara.app.R
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.sonara.app.logic.DataIO
import com.sonara.app.service.Dnd
import com.sonara.app.service.NotifierListener
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

@Composable
internal fun BackupPanel(onRestored: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf<DataIO.Preview?>(null) }
    var custom by rememberSaveable { mutableStateOf(false) }
    var archive by rememberSaveable { mutableStateOf(true) }
    var labels by rememberSaveable { mutableStateOf(true) }
    var rules by rememberSaveable { mutableStateOf(true) }
    var settings by rememberSaveable { mutableStateOf(true) }
    fun message(text: String) = Toast.makeText(context, text, Toast.LENGTH_LONG).show()

    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            busy = true
            val ok = withContext(NonCancellable) {
                DataIO.export(context, uri, !custom || archive, !custom || settings,
                    !custom || rules, !custom || labels)
            }
            busy = false
            message(if (ok) appString(R.string.backup_saved) else appString(R.string.export_failed_check_storage_space_and))
        }
    }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            busy = true
            preview = DataIO.inspect(context, uri)
            busy = false
            if (preview == null) message(appString(R.string.file_unavailable_damaged_or_unsupported))
        }
    }
    Text(appString(R.string.backup), style = MaterialTheme.typography.titleMedium)
    Text(appString(R.string.the_json_file_is_not_password),
        style = MaterialTheme.typography.bodySmall)
    Button(onClick = {
        custom = false
        save.launch("Sonara_Backup_${LocalDate.now()}.json")
    }, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text(appString(R.string.export_all)) }
    OutlinedButton(onClick = { custom = !custom }, enabled = !busy) { Text(appString(R.string.choose_what_to_export)) }
    if (custom) {
        BackupOption(appString(R.string.rules), rules) { rules = it }
        BackupOption(appString(R.string.full_history_with_labels), archive) { archive = it }
        if (!archive) BackupOption(appString(R.string.entries_with_ml_labels), labels) { labels = it }
        BackupOption(appString(R.string.settings_and_sounds), settings) { settings = it }
        androidx.compose.material3.FilledTonalButton(onClick = { save.launch("Sonara_Partial_${LocalDate.now()}.json") },
            enabled = !busy && (archive || labels || rules || settings)) { Text(appString(R.string.export_selected)) }
    }
    OutlinedButton(onClick = { open.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) },
        enabled = !busy) { Text(appString(R.string.restore_from_json)) }
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    preview?.let { copy ->
        DisposableEffect(copy) { onDispose { if (!busy) copy.close() } }
        AlertDialog(onDismissRequest = { if (!busy) preview = null },
            title = { Text(appString(R.string.restore_sonara)) },
            text = {
                Text(buildString {
                    append(appString(R.string.backup_summary, copy.rules, copy.records, copy.labels, copy.melodies))
                    append(appString(R.string.entries_will_be_added_app_rules))
                    if (copy.hasSettings) append(appString(R.string.settings_will_be_restored_app_lock))
                })
            },
            confirmButton = {
                Button(enabled = !busy, onClick = {
                    busy = true
                    scope.launch {
                        withContext(NonCancellable) {
                            val result = copy.use { DataIO.restore(context, it) }
                            if (result == null) message(appString(R.string.couldn_t_restore_data))
                            else {
                                onRestored()
                                runCatching { Dnd.apply(context) }
                                NotifierListener.instance?.updateStatusNote()
                                NotifierListener.requestSweep()
                                message(appString(R.string.rules_imported_new_entries, result.rules, result.records, result.restoredLabels))
                            }
                            preview = null
                            busy = false
                        }
                    }
                }) { Text(appString(R.string.restore)) }
            },
            dismissButton = { androidx.compose.material3.FilledTonalButton(enabled = !busy, onClick = { preview = null }) { Text(appString(R.string.cancel)) } })
    }
}

@Composable
private fun BackupOption(label: String, checked: Boolean, change: (Boolean) -> Unit) {
    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Checkbox(checked, change)
        Text(label)
    }
}
