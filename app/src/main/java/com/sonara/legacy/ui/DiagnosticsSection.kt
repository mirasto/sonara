package com.sonara.legacy.ui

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
import com.sonara.legacy.service.Diagnostics
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun DiagnosticsSection() {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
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
            Toast.makeText(context, if (ok) "Звіт збережено" else "Звіт не збережено", Toast.LENGTH_SHORT).show()
        }
    }
    val data = snapshot
    if (data == null) {
        Text(if (failed) "Дані тимчасово недоступні" else "Збираємо показники…")
        return
    }
    Text("Оновлення кожні 5 с. Лічильники зберігаються до скидання.",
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
    Text("Журнал за 7 днів · до 10 МБ", style = MaterialTheme.typography.titleMedium)
    Text("Звіт містить час і тип події без текстів сповіщень, контактів і назв застосунків.",
        style = MaterialTheme.typography.bodySmall)
    Button(onClick = { export.launch("Sonara_Diagnostics.txt") }) { Text("Експортувати звіт") }
    androidx.compose.material3.FilledTonalButton(onClick = { confirm = true }) { Text("Скинути діагностику") }
    listOf("Останні помилки" to data.errors, "Останні події" to data.events).forEach { (title, rows) ->
        Text(title, style = MaterialTheme.typography.titleMedium)
        if (rows.isEmpty()) Text("Записів немає")
        rows.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
    }
    if (confirm) AlertDialog(onDismissRequest = { confirm = false },
        title = { Text("Очистити журнал і лічильники?") },
        text = { Text("Архів сповіщень і правила залишаться без змін.") },
        confirmButton = { androidx.compose.material3.FilledTonalButton(onClick = {
            confirm = false
            scope.launch {
                runCatching { Diagnostics.clear(); snapshot = Diagnostics.snapshot() }
                    .onFailure { Toast.makeText(context, "Не вдалося очистити журнал", Toast.LENGTH_SHORT).show() }
            }
        }) { Text("Очистити") } },
        dismissButton = { androidx.compose.material3.FilledTonalButton(onClick = { confirm = false }) { Text("Скасувати") } })
}
