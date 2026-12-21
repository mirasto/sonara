package com.sonara.legacy.ui

import androidx.compose.foundation.clickable
import com.sonara.legacy.logic.*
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text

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

    val apps = rememberApplications()
    val names = remember(apps) { apps.associate { it.pkg to it.label } }
    val calls = LocalAppearance.current.calls
    var pendingDelete by remember { mutableStateOf<Pair<Boolean, Long>?>(null) }
    pendingDelete?.let { (call, id) ->
        ConfirmDialog("Видалити правило?", "Наступні сповіщення або виклики оброблятимуться без цього правила.",
            { pendingDelete = null }) {
            pendingDelete = null
            scope.launch {
                if (call) db.ruleDao().deleteCallRule(id) else db.ruleDao().deleteSenderRule(id)
                com.sonara.legacy.service.NotifierListener.requestSweep()
            }
        }
    }
    val senderRules by remember(db) { db.ruleDao().senderRules() }.collectAsState(initial = emptyList())
    val callRules by remember(db) { db.ruleDao().callRules() }.collectAsState(initial = emptyList())

    var editing by remember { mutableStateOf<SenderRule?>(null) }
    var showCallDialog by remember { mutableStateOf(false) }
    var callMode by remember { mutableStateOf(prefs.callMode) }

    LazyColumn(modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        item {
            PageTitle("Правила")
            Hint("Пріоритет · вміст → заголовок → застосунок → ML")
            SwitchRow("Фільтрація дзвінків", calls) { prefs.callsEnabled = it }
            if (!calls) {
                Hint("Увімкніть, щоб додати номер або шаблон.")
            } else {
                CallAccess()
                OutlinedButton(onClick = { showCallDialog = true }) { Text("Додати номер або шаблон") }
            }
            if (senderRules.isEmpty()) {
                Spacer(Modifier.padding(top = 12.dp))
                SettingsGroup {
                    Text("Немає правил для сповіщень", style = MaterialTheme.typography.titleMedium)
                    Hint("Для навчання ML ставте мітки у сповіщеннях.")
                    OutlinedButton(onClick = onArchive) { Text("До сповіщень") }
                }
            }
            Text("Вміст і заголовки", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(vertical = 12.dp))
        }
        item {
            OutlinedButton(onClick = { editing = SenderRule(pkg = null, pattern = "", inText = false,
                action = Action.SILENCE) }) { Text("Створити правило") }
        }

        items(senderRules.sortedWith(ruleOrder), key = { "s${it.id}" }) { r ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.background(MaterialTheme.colorScheme.surface, MaterialTheme.shapes.medium).clickable { editing = r }.padding(12.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(r.explanation().substringBeforeLast("\n"), fontWeight = FontWeight.SemiBold, maxLines = 3)
                    Text(
                        (r.pkg?.let { names[it] ?: "Видалений застосунок" } ?: "будь-який застосунок") +
                                " · Змінити" +
                                " · спрацювань ${r.hits}",
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
                ActionChip(r.action)
                IconButton(onClick = { pendingDelete = false to r.id }) {
                    Icon(Icons.Filled.Delete, contentDescription = "Видалити")
                }
            }
            Spacer(Modifier.padding(bottom = 8.dp))
        }
        if (calls) {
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
                    IconButton(onClick = { pendingDelete = true to r.id }) {
                        Icon(Icons.Filled.Delete, contentDescription = "Видалити")
                    }
                }
                Spacer(Modifier.padding(bottom = 8.dp))
            }
            item {
                Hint("Наприклад, +38067* охоплює номери з таким початком.")
            }
        }
    }

    editing?.let { rule ->
        val name = if (rule.id == 0L) null else rule.pkg?.let(names::get)
        RuleEditor(rule, fixedAppName = name) { editing = null }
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
                    enabled = pattern.length <= 64 && pattern.any { it.isDigit() } && pattern.all { it.isDigit() || it in "+* ()-" },
                    onClick = {
                        scope.launch { db.ruleDao().insertCallRule(CallRule(pattern = pattern.trim(), action = action)) }
                        showCallDialog = false
                    },
                ) { Text("Зберегти") }
            },
            dismissButton = { androidx.compose.material3.FilledTonalButton(onClick = { showCallDialog = false }) { Text("Скасувати") } },
        )
    }
}
