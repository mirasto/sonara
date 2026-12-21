package com.sonara.legacy.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.foundation.layout.*
import androidx.compose.ui.platform.testTag
import androidx.room.withTransaction
import androidx.compose.material3.Surface
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import com.sonara.legacy.data.Db
import com.sonara.legacy.data.NotifRecord
import com.sonara.legacy.ml.Ml
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val timeFmt = SimpleDateFormat("dd.MM HH:mm:ss", Locale.getDefault())

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun ArchiveScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val db = remember { Db.get(context) }
    val scope = rememberCoroutineScope()
    var review by remember { mutableStateOf(false) }
    val records by androidx.compose.runtime.key(review) { remember(db, review) {
        if (review) db.notifDao().pendingReview() else db.notifDao().recent()
    }.collectAsState(initial = emptyList()) }

    var query by remember { mutableStateOf("") }
    var onlyCalls by remember { mutableStateOf(false) }
    var onlyLabeled by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<NotifRecord?>(null) }

    val calls = LocalAppearance.current.calls
    var undo by remember { mutableStateOf<NotifRecord?>(null) }
    fun label(row: NotifRecord, next: String?, restoring: Boolean = false) {
        if (!restoring && row.userLabel == next) return
        undo = if (restoring) null else row
        if (selected?.id == row.id) selected = row.copy(userLabel = next)
        scope.launch {
            db.notifDao().setLabel(row.id, next)
            Ml.rebuildAsync(db)
        }
    }
    @Composable fun UndoRow() {
        undo?.let { old ->
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text("Мітку збережено", Modifier.weight(1f), color = MaterialTheme.colorScheme.primary)
                TextButton(onClick = { label(old, old.userLabel, true) }) { Text("Скасувати") }
            }
        }
    }
    val filtered = remember(records, query, onlyCalls, onlyLabeled, calls) {
        records.filter { r ->
            (calls || !r.isCall) && (!onlyCalls || r.isCall) &&
                (!onlyLabeled || r.userLabel != null) &&
                (query.isBlank() || r.appLabel.contains(query, true) || r.title.contains(query, true) ||
                    r.text.contains(query, true) || r.pkg.contains(query, true))
        }
    }
    val byDay = remember(filtered) {
        val zone = java.time.ZoneId.systemDefault()
        filtered.groupBy { java.time.Instant.ofEpochMilli(it.postedAt).atZone(zone).toLocalDate() }
    }
    val day = remember {
        java.time.format.DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.forLanguageTag("uk-UA"))
    }

    Column(modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        var menu by remember { mutableStateOf(false) }
        val title = when {
            review -> "Потребують перевірки"
            onlyLabeled -> "Навчальні приклади"
            onlyCalls -> "Історія дзвінків"
            else -> "Фільтри"
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            PageTitle("Архів")
            Spacer(Modifier.weight(1f))
            Box {
                TextButton(onClick = { menu = true }) { Text(title) }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    val options = listOf("Усі", "Потребують перевірки", "Навчальні приклади") +
                        if (calls) listOf("Історія дзвінків") else emptyList()
                    options.forEachIndexed { i, name ->
                        DropdownMenuItem(text = { Text(name) }, onClick = {
                            review = i == 1
                            onlyLabeled = i == 2
                            onlyCalls = i == 3
                            menu = false
                        })
                    }
                }
            }
        }
        SearchBox(query, "Пошук в архіві") { query = it }
        Spacer(Modifier.height(8.dp))
        if (onlyLabeled) Hint("Сповіщення, яким ви поставили мітку для навчання Sonara.")
        if (selected == null) UndoRow()
        if (review) Text("Непевні рішення. Виберіть дію під сповіщенням для навчання.",
            style = MaterialTheme.typography.bodySmall)
        LazyColumn(Modifier.fillMaxSize()) {
            if (filtered.isEmpty()) item {
                SettingsGroup {
                    Text(when {
                        query.isNotBlank() -> "Нічого не знайдено"
                        review -> "Усе перевірено"
                        onlyLabeled -> "Міток поки немає"
                        onlyCalls -> "Викликів поки немає"
                        else -> "Архів порожній"
                    }, style = MaterialTheme.typography.titleMedium)
                    Hint(when {
                        query.isNotBlank() -> "Змініть пошуковий запит або фільтр."
                        onlyLabeled -> "Відкрийте сповіщення й виберіть мітку."
                        review -> "Тут з’являться повідомлення, щодо яких Sonara не впевнена."
                        onlyCalls -> "Тут з’являться виклики, які Android передасть Sonara."
                        else -> "Нові сповіщення з’являться тут. Перевірте доступ у налаштуваннях."
                    })
                }
            }
            byDay.forEach { (date, events) ->
                item { Text(day.format(date), Modifier.padding(vertical = 10.dp), fontWeight = FontWeight.SemiBold) }
                items(events, key = { it.id }) { r ->
                    Surface(Modifier.padding(bottom = 8.dp), shape = MaterialTheme.shapes.medium) {
                        Column(
                            Modifier.fillMaxWidth()
                                .clickable { undo = null; selected = r }
                                .padding(12.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (!r.isCall) AppIcon(r.pkg, context, 28)
                                Spacer(Modifier.width(8.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        "${r.appLabel}${if (r.title.isNotBlank()) " · ${r.title}" else ""}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                    )
                                    if (r.text.isNotBlank()) Text(
                                        r.text,
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 2,
                                    )
                                    Text(
                                        timeFmt.format(Date(r.postedAt)),
                                        style = MaterialTheme.typography.labelSmall,
                                    )
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    ActionChip(r.verdict)
                                    r.userLabel?.let {
                                        Spacer(Modifier.padding(1.dp))
                                        Text("мітка · ${actionName(it)}", style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                            }
                            if (r.verdictSource.startsWith("ML?") && r.userLabel == null) {
                                Text("Потрібна перевірка", color = MaterialTheme.colorScheme.primary,
                                    style = MaterialTheme.typography.labelMedium)
                                if (review) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    for (action in listOf(Action.ALLOW, Action.SILENCE, Action.BLOCK)) {
                                        FilterChip(false, {
                                            label(r, action)
                                        }, { Text(actionName(action)) })
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    selected?.let { r ->
        var extra by remember(r.id) { mutableStateOf(false) }
        ModalBottomSheet(onDismissRequest = { selected = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    if (!r.isCall) AppIcon(r.pkg, context, 32)
                    Text(r.appLabel, Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.titleMedium)
                    Hint(timeFmt.format(Date(r.postedAt)))
                }
                Column(Modifier.heightIn(max = 180.dp).verticalScroll(rememberScrollState())) {
                    if (r.title.isNotBlank()) Text(r.title, fontWeight = FontWeight.SemiBold)
                    if (r.text.isNotBlank()) Text(r.text)
                }
                HorizontalDivider()
                Text("Рішення Sonara", style = MaterialTheme.typography.titleMedium)
                Hint("${actionName(r.verdict)} · ${r.verdictSource}")
                if (!r.isCall) {
                    Text("Навчити Sonara", style = MaterialTheme.typography.headlineSmall)
                    Hint("Що робити зі схожими сповіщеннями? Мітка зберігається одразу.")
                    for (a in listOf(Action.ALLOW, Action.SILENCE, Action.BLOCK)) {
                        Surface(selected = r.userLabel == a, onClick = { label(r, a) },
                            modifier = Modifier.fillMaxWidth().testTag("label-$a"),
                            color = if (r.userLabel == a) MaterialTheme.colorScheme.primaryContainer
                                else MaterialTheme.colorScheme.surfaceVariant, shape = MaterialTheme.shapes.medium) {
                            Text(actionName(a), Modifier.padding(15.dp), style = MaterialTheme.typography.titleMedium)
                        }
                    }
                    UndoRow()
                    Row {
                        Button(onClick = { extra = !extra }, colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer)) { Text(if (extra) "Згорнути" else "Додатково") }
                        if (r.userLabel != null) TextButton(onClick = { label(r, null) }) { Text("Зняти мітку") }
                    }
                    if (extra) {
                        val rules by remember(db) { db.ruleDao().appRules() }.collectAsState(initial = emptyList())
                        ArchiveRules(r, rules.firstOrNull { it.pkg == r.pkg }?.action ?: Action.ML)
                    }
                }
                Button(onClick = { selected = null }, modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
                    Text("Готово")
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ArchiveRules(r: NotifRecord, current: String) {
    val db = Db.get(LocalContext.current)
    val dao = db.ruleDao()
    val scope = rememberCoroutineScope()
    val senders by remember(dao) { dao.senderRules() }.collectAsState(initial = emptyList())
    Text("Увесь застосунок · ${r.appLabel}", style = MaterialTheme.typography.titleMedium)
    Hint("Фіксована дія замінює вибір ML для всіх сповіщень цього застосунку. Для навчання достатньо мітки.")
    val actions = listOf(Action.DEFAULT, Action.ALLOW, Action.SILENCE, Action.BLOCK)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (a in listOf(Action.ML) + actions.drop(1)) FilterChip(current == a, {
            scope.launch {
                if (a == Action.ML) dao.deleteAppRule(r.pkg)
                else dao.upsertAppRule(com.sonara.legacy.data.AppRule(r.pkg, r.appLabel, a))
                com.sonara.legacy.service.NotifierListener.requestSweep()
            }
        }, { Text(actionName(a)) })
    }
    if (r.title.isBlank()) return
    Text("Заголовок «${r.title}»", style = MaterialTheme.typography.titleMedium)
    Hint("Якщо заголовок містить цей текст, правило має пріоритет над вибором застосунку й ML.")
    fun matches(rule: com.sonara.legacy.data.SenderRule) =
        rule.pkg == r.pkg && !rule.inText && rule.pattern.equals(r.title, true)
    val active = senders.firstOrNull(::matches)?.action ?: Action.DEFAULT
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (a in actions) FilterChip(active == a, {
            scope.launch {
                db.withTransaction {
                    dao.senderRulesSnapshot().filter(::matches).forEach { dao.deleteSenderRule(it.id) }
                    if (a != Action.DEFAULT) dao.insertSenderRule(com.sonara.legacy.data.SenderRule(
                        pkg = r.pkg, pattern = r.title, inText = false, action = a))
                }
                com.sonara.legacy.service.NotifierListener.requestSweep()
            }
        }, { Text(if (a == Action.DEFAULT) "Без правила" else actionName(a)) })
    }
}
