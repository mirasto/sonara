package com.sonara.app.ui

import com.sonara.app.AppLanguage.string as appString
import com.sonara.app.R
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.sonara.app.data.Action
import com.sonara.app.data.Db
import com.sonara.app.data.SenderRule
import com.sonara.app.logic.*
import com.sonara.app.service.NotifierListener
import kotlinx.coroutines.*

@Composable
internal fun RuleEditor(initial: SenderRule, fixedAppName: String? = null, close: () -> Unit) {
    val db = Db.get(LocalContext.current)
    val dao = db.ruleDao()
    val scope = rememberCoroutineScope()
    var rule by remember { mutableStateOf(initial) }
    var title by remember { mutableStateOf(if (initial.contentMode == null) initial.pattern else initial.titleFilter.orEmpty()) }
    var field by remember { mutableStateOf(TextFieldValue(if (initial.contentMode == null) "" else initial.pattern)) }
    var choose by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var menu by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val mode = rule.contentMode?.let(ContentMode::valueOf) ?: ContentMode.PHRASE
    val draft = if (field.text.isBlank()) {
        rule.copy(pattern = title.trim(), titleFilter = null, contentMode = null)
    } else {
        rule.copy(pattern = field.text.trim(), titleFilter = title.trim().ifEmpty { null },
            contentMode = mode.name, inText = false)
    }
    val valid = remember(draft) { draft.validCondition() }
    val rules by remember(dao) { dao.senderRules() }.collectAsState(initial = emptyList())
    val appRules by remember(dao) { dao.appRules() }.collectAsState(initial = emptyList())
    val appAction = appRules.find { it.pkg == draft.pkg }?.action
    val duplicate = rules.firstOrNull {
        it.id != draft.id && it.pkg == draft.pkg && it.contentMode == draft.contentMode &&
            it.inText == draft.inText && it.titleFilter.equals(draft.titleFilter, true) &&
            it.pattern.equals(draft.pattern, draft.contentMode != ContentMode.REGEX.name)
    }
    AlertDialog(onDismissRequest = { if (!saving) close() },
        title = { Text(if (initial.id == 0L) appString(R.string.create_rule) else appString(R.string.edit_rule)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (initial.id != 0L || fixedAppName != null) {
                    Text(if (initial.pkg == null) appString(R.string.all_apps) else fixedAppName ?: initial.pkg,
                        style = MaterialTheme.typography.titleSmall)
                } else {
                    val apps = rememberApplications()
                    OutlinedButton(onClick = { choose = !choose }) {
                        Text(apps.find { it.pkg == rule.pkg }?.label ?: rule.pkg ?: appString(R.string.all_apps))
                    }
                    if (choose) {
                        SearchBox(query, appString(R.string.find_app)) { query = it }
                        LazyColumn(Modifier.heightIn(max = 180.dp)) {
                            item { FilledTonalButton(onClick = { rule = rule.copy(pkg = null); choose = false }) { Text(appString(R.string.all_apps)) } }
                            items(apps.filter { it.label.contains(query, true) }, key = { it.pkg }) { app ->
                                FilledTonalButton(onClick = { rule = rule.copy(pkg = app.pkg); choose = false }) { Text(app.label) }
                            }
                        }
                    }
                }
                OutlinedTextField(title, { title = it }, label = { Text(appString(R.string.title)) },
                    modifier = Modifier.fillMaxWidth(), singleLine = true)
                if (!initial.inText) {
                    OutlinedTextField(field, { field = it }, label = {
                        Text(if (mode == ContentMode.PHRASE || field.text.isBlank()) appString(R.string.content) else appString(R.string.content_prefix) + mode.label)
                    }, trailingIcon = {
                        Box {
                            IconButton(onClick = { menu = true }) {
                                Icon(Icons.Filled.ArrowDropDown, contentDescription = appString(R.string.match_type))
                            }
                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                ContentMode.entries.forEach {
                                    DropdownMenuItem(text = { Text(it.label) }, onClick = {
                                        rule = rule.copy(contentMode = it.name); menu = false
                                    })
                                }
                            }
                        }
                    }, modifier = Modifier.fillMaxWidth(), maxLines = 3, isError = !valid && field.text.isNotBlank())
                }
                if (!field.selection.collapsed) {
                    FilledTonalButton(onClick = {
                        field = TextFieldValue(field.text.substring(field.selection.min, field.selection.max))
                    }) { Text(appString(R.string.keep_selection)) }
                }
                if (initial.inText) Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(rule.inText, { rule = rule.copy(inText = it) })
                    Text(appString(R.string.also_search_message_text))
                } else if (!valid && field.text.isNotBlank()) {
                    Hint(if (mode == ContentMode.REGEX) appString(R.string.check_the_re_expression_up_to) else appString(R.string.check_the_condition))
                }
                ChoiceRow(listOf(Action.ALLOW to appString(R.string.action_sound), Action.SILENCE to appString(R.string.action_quiet),
                    Action.BLOCK to appString(R.string.action_block)), rule.action, "sender") { rule = rule.copy(action = it) }
                if (appAction != null && appAction != Action.ML && appAction != Action.DEFAULT && appAction != draft.action)
                    Hint(appString(R.string.for_matches_this_rule_overrides_the) + actionName(appAction) + "».")
                if (duplicate != null) Hint(appString(R.string.this_condition_already_exists) + actionName(duplicate.action) +
                    appString(R.string.the_older_rule_wins_a_tie))
                key(draft) { CheckRule(db, draft, valid) }
                if (failed) Text(appString(R.string.couldn_t_save_the_rule), color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            Button(enabled = valid && !saving && duplicate == null, onClick = {
                saving = true
                scope.launch {
                    try {
                        if (draft.id == 0L) dao.insertSenderRule(draft)
                        else check(dao.editSender(draft.id, draft.pkg, draft.pattern, draft.inText,
                            draft.action, draft.contentMode, draft.titleFilter) == 1)
                        NotifierListener.requestSweep()
                        close()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        failed = true
                        saving = false
                    }
                }
            }) { Text(appString(R.string.save)) }
        },
        dismissButton = { FilledTonalButton(enabled = !saving, onClick = close) { Text(appString(R.string.cancel)) } })
}

@Composable
private fun CheckRule(db: Db, draft: SenderRule, valid: Boolean) {
    var preview by remember { mutableStateOf<RulePreview?>(null) }
    var running by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    var expanded by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    FilledTonalButton(enabled = valid && !running, onClick = {
        running = true
        error = false
        scope.launch {
            try {
                preview = withContext(Dispatchers.Default) { previewRule(db, draft) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                error = true
            } finally {
                running = false
            }
        }
    }) { Text(if (running) appString(R.string.checking) else appString(R.string.test_rule)) }
    if (error) Hint(appString(R.string.couldn_t_test_the_rule))
    preview?.let { p ->
        Text(appString(R.string.matches_all_time_in_days, p.total, p.recent))
        if (p.loses > 0) Hint(appString(R.string.another_rule_takes_priority_in_cases, p.loses))
        if (p.overrides > 0) Hint(appString(R.string.this_rule_changes_the_outcome_of, p.overrides))
        if (p.total > 0) {
            OutlinedButton(onClick = { expanded = !expanded }) {
                Text(if (expanded) appString(R.string.hide_matches) else appString(R.string.view_matches))
            }
            if (expanded) {
                if (p.total > p.examples.size) Hint(appString(R.string.latest_matches, p.examples.size))
                p.examples.forEach { (record, winner) ->
                    HorizontalDivider()
                    Text(record.appLabel + " · " + record.title, style = MaterialTheme.typography.titleSmall)
                    Text(record.text, style = MaterialTheme.typography.bodySmall, maxLines = 3)
                    Hint(actionName(winner.action) + " · " + if (winner == draft) appString(R.string.this_rule) else winner.explanation())
                }
            }
        }
    }
}
