package com.sonara.legacy.ui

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
import com.sonara.legacy.logic.DataIO
import com.sonara.legacy.service.Dnd
import com.sonara.legacy.service.NotifierListener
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
            message(if (ok) "Копію збережено" else "Експорт не завершено. Перевірте місце та доступ до мелодій.")
        }
    }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            busy = true
            preview = DataIO.inspect(context, uri)
            busy = false
            if (preview == null) message("Файл недоступний, пошкоджений або має невідомий формат")
        }
    }
    Text("Резервне копіювання", style = MaterialTheme.typography.titleMedium)
    Text("JSON без пароля містить приватні повідомлення й номери. Зберігайте його в захищеному місці.",
        style = MaterialTheme.typography.bodySmall)
    Button(onClick = {
        custom = false
        save.launch("Sonara_Backup_${LocalDate.now()}.json")
    }, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text("Експортувати все") }
    OutlinedButton(onClick = { custom = !custom }, enabled = !busy) { Text("Вибрати дані для експорту") }
    if (custom) {
        BackupOption("Правила", rules) { rules = it }
        BackupOption("Увесь архів із мітками", archive) { archive = it }
        if (!archive) BackupOption("Записи з мітками ML", labels) { labels = it }
        BackupOption("Налаштування та мелодії", settings) { settings = it }
        androidx.compose.material3.FilledTonalButton(onClick = { save.launch("Sonara_Partial_${LocalDate.now()}.json") },
            enabled = !busy && (archive || labels || rules || settings)) { Text("Експортувати вибране") }
    }
    OutlinedButton(onClick = { open.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) },
        enabled = !busy) { Text("Відновити з JSON") }
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    preview?.let { copy ->
        DisposableEffect(copy) { onDispose { if (!busy) copy.close() } }
        AlertDialog(onDismissRequest = { if (!busy) preview = null },
            title = { Text(if (copy.legacy) "Імпорт Sonara" else "Відновлення Sonara") },
            text = {
                Text(buildString {
                    append("Правил — ${copy.rules}\nЗаписів — ${copy.records}\nМіток — ${copy.labels}\nАудіофайлів — ${copy.melodies}\n\n")
                    append("Записи буде додано. Правила застосунків із копії замінять відповідні поточні правила.")
                    if (copy.hasSettings) append(" Налаштування буде відновлено. Захист входу та шифрування залишаться без змін.")
                    if (copy.legacy) append(" Цей формат не має контрольної суми.")
                })
            },
            confirmButton = {
                Button(enabled = !busy, onClick = {
                    busy = true
                    scope.launch {
                        withContext(NonCancellable) {
                            val result = copy.use { DataIO.restore(context, it) }
                            if (result == null) message("Не вдалося відновити дані")
                            else {
                                onRestored()
                                runCatching { Dnd.apply(context) }
                                NotifierListener.instance?.updateStatusNote()
                                NotifierListener.requestSweep()
                                message("Імпортовано правил — ${result.rules}, нових записів — ${result.records}")
                            }
                            preview = null
                            busy = false
                        }
                    }
                }) { Text("Відновити") }
            },
            dismissButton = { androidx.compose.material3.FilledTonalButton(enabled = !busy, onClick = { preview = null }) { Text("Скасувати") } })
    }
}

@Composable
private fun BackupOption(label: String, checked: Boolean, change: (Boolean) -> Unit) {
    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Checkbox(checked, change)
        Text(label)
    }
}
