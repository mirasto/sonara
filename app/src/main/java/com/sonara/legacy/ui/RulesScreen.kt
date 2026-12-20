package com.sonara.legacy.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.foundation.background
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sonara.legacy.data.Action
import com.sonara.legacy.data.CallRule
import com.sonara.legacy.data.Db
import com.sonara.legacy.data.Prefs
import com.sonara.legacy.data.SenderRule
import kotlinx.coroutines.launch

@Composable
fun RulesScreen(modifier: Modifier = Modifier, onArchive: () -> Unit = {}) {
    val context = LocalContext.current
    val db = remember { Db.get(context) }
    val prefs = remember { Prefs.get(context) }
    val scope = rememberCoroutineScope()

    val senderRules by remember(db) { db.ruleDao().senderRules() }.collectAsState(initial = emptyList())
    val callRules by remember(db) { db.ruleDao().callRules() }.collectAsState(initial = emptyList())

    var showSenderDialog by remember { mutableStateOf(false) }
    var showCallDialog by remember { mutableStateOf(false) }
    var callMode by remember { mutableStateOf(prefs.callMode) }

    LazyColumn(modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        item {
            PageTitle("Правила")
            Text(
                "Відправники",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
            )
            Text(
                "Ці правила мають пріоритет над правилами застосунків. " +
                        "Пошук працює за заголовком або текстом сповіщення.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        items(senderRules, key = { "s${it.id}" }) { r ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.background(MaterialTheme.colorScheme.surface, MaterialTheme.shapes.medium).padding(12.dp)) {
                Column(Modifier.weight(1f)) {
                    Text("«${r.pattern}»", fontWeight = FontWeight.SemiBold)
                    Text(
                        (r.pkg ?: "будь-який застосунок") +
                                (if (r.inText) " · заголовок і текст" else " · лише заголовок") +
                                " · спрацювань ${r.hits}",
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
                ActionChip(r.action)
                IconButton(onClick = { scope.launch { db.ruleDao().deleteSenderRule(r.id) } }) {
                    Icon(Icons.Filled.Delete, contentDescription = "Видалити")
                }
            }
            Spacer(Modifier.padding(bottom = 8.dp))
        }
        item {
            OutlinedButton(onClick = { showSenderDialog = true }, modifier = Modifier.padding(vertical = 8.dp)) {
                Text("Додати відправника")
            }
        }

        item {
            Text(
                "Дзвінки",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(top = 16.dp, bottom = 4.dp),
            )
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = callMode == "ALL", onClick = {
                        callMode = "ALL"; prefs.callMode = "ALL"
                    })
                    Text("Усі, крім заблокованих")
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = callMode == "WHITELIST", onClick = {
                        callMode = "WHITELIST"; prefs.callMode = "WHITELIST"
                    })
                    Text("Лише дозволені")
                }
            }
        }
        items(callRules, key = { "c${it.id}" }) { r ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.background(MaterialTheme.colorScheme.surface, MaterialTheme.shapes.medium).padding(12.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(r.pattern, fontWeight = FontWeight.SemiBold)
                    Text("спрацювань ${r.hits}", style = MaterialTheme.typography.labelSmall)
                }
                ActionChip(r.action)
                IconButton(onClick = { scope.launch { db.ruleDao().deleteCallRule(r.id) } }) {
                    Icon(Icons.Filled.Delete, contentDescription = "Видалити")
                }
            }
            Spacer(Modifier.padding(bottom = 8.dp))
        }
        item {
            OutlinedButton(onClick = { showCallDialog = true }, modifier = Modifier.padding(vertical = 8.dp)) {
                Text("Додати номер")
            }
            Text(
                "Введіть номер у будь-якому форматі. Зіставляються останні цифри. " +
                        "Можна вказати частину номера або шаблон, наприклад +38067*.",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(bottom = 24.dp),
            )
        }
    }

    if (showSenderDialog) {
        var pattern by remember { mutableStateOf("") }
        var pkg by remember { mutableStateOf("") }
        var inText by remember { mutableStateOf(false) }
        var action by remember { mutableStateOf(Action.BLOCK) }
        AlertDialog(
            onDismissRequest = { showSenderDialog = false },
            title = { Text("Правило відправника") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = pattern, onValueChange = { pattern = it },
                        label = { Text("Текст для пошуку або ім’я") }, singleLine = true)
                    OutlinedTextField(value = pkg, onValueChange = { pkg = it },
                        label = { Text("Пакет застосунку (необов’язково)") }, singleLine = true)
                    if (pkg.isBlank()) {
                        Text(
                            "Без пакета правило діятиме в усіх застосунках. " +
                                    "Ім’я відправника можна підробити. " +
                                    "Для надійності вкажіть пакет.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = inText, onCheckedChange = { inText = it })
                        Text("Шукати також у тексті")
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(Action.ALLOW, Action.SILENCE, Action.BLOCK).forEach { a ->
                            FilterChip(selected = action == a, onClick = { action = a },
                                label = { Text(actionName(a)) })
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = pattern.isNotBlank(),
                    onClick = {
                        scope.launch {
                            db.ruleDao().insertSenderRule(
                                SenderRule(pkg = pkg.trim().ifBlank { null }, pattern = pattern.trim(),
                                    inText = inText, action = action)
                            )
                            com.sonara.legacy.service.NotifierListener.requestSweep()
                        }
                        showSenderDialog = false
                    },
                ) { Text("Зберегти") }
            },
            dismissButton = { TextButton(onClick = { showSenderDialog = false }) { Text("Скасувати") } },
        )
    }

    if (showCallDialog) {
        var pattern by remember { mutableStateOf("") }
        var action by remember { mutableStateOf(if (callMode == "WHITELIST") Action.ALLOW else Action.BLOCK) }
        AlertDialog(
            onDismissRequest = { showCallDialog = false },
            title = { Text("Phone number rule") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = pattern, onValueChange = { pattern = it },
                        label = { Text("Номер або шаблон (+38067*)") }, singleLine = true)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(Action.ALLOW, Action.BLOCK).forEach { a ->
                            FilterChip(selected = action == a, onClick = { action = a },
                                label = { Text(if (a == Action.ALLOW) "Пропускати" else "Блокувати") })
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = pattern.isNotBlank(),
                    onClick = {
                        scope.launch { db.ruleDao().insertCallRule(CallRule(pattern = pattern.trim(), action = action)) }
                        showCallDialog = false
                    },
                ) { Text("Зберегти") }
            },
            dismissButton = { TextButton(onClick = { showCallDialog = false }) { Text("Скасувати") } },
        )
    }
}
