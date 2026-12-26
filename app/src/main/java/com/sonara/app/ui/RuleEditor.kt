package com.sonara.app.ui

import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sonara.app.AppLanguage.string as appString
import com.sonara.app.R
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.runtime.*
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
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Info
import androidx.compose.ui.platform.testTag

/** [fixedAppName] locks the app. [appName] is set when the rule comes from a notification, so the app is not asked again. */
@Composable
internal fun RuleEditor(initial: SenderRule, fixedAppName: String? = null, appName: String? = null, close: () -> Unit) {
    val db = Db.get(LocalContext.current)
    val dao = db.ruleDao()
    val scope = rememberCoroutineScope()
    var rule by remember { mutableStateOf(initial) }
    var title by remember { mutableStateOf(if (initial.contentMode == null) initial.pattern else initial.titleFilter.orEmpty()) }
    var field by remember { mutableStateOf(TextFieldValue(if (initial.contentMode == null) "" else initial.pattern)) }
    var choose by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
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
    val rules by remember(dao) { dao.senderRules() }.collectAsStateWithLifecycle(initialValue = emptyList())
    val appRules by remember(dao) { dao.appRules() }.collectAsStateWithLifecycle(initialValue = emptyList())
    val appAction = appRules.find { it.pkg == draft.pkg }?.action
    val duplicate = rules.firstOrNull {
        it.id != draft.id && it.pkg == draft.pkg && it.contentMode == draft.contentMode &&
            it.inText == draft.inText && it.titleFilter.equals(draft.titleFilter, true) &&
            it.pattern.equals(draft.pattern, draft.contentMode != ContentMode.REGEX.name)
    }
    val colors = MaterialTheme.colorScheme
    Sheet(if (initial.id == 0L) appString(R.string.create_rule) else appString(R.string.edit_rule),
        onDismiss = { if (!saving) close() }, detail = appName.orEmpty(),
        footer = {
            ButtonRow {
                PlainButton(appString(R.string.cancel), Modifier.weight(1f), enabled = !saving, onClick = close)
                MainButton(appString(R.string.save), Modifier.weight(1f), enabled = valid && !saving && duplicate == null) {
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
                }
            }
        }) {
        if (appName == null) SubTitle(appString(R.string.apps))
        if (appName == null && (initial.id != 0L || fixedAppName != null)) {
            RowGroup(color = colors.background) {
                ListRow(if (initial.pkg == null) appString(R.string.all_apps) else fixedAppName ?: initial.pkg,
                    icon = Icons.Outlined.Apps)
            }
        } else if (appName == null) {
            val apps = rememberApplications()
            RowGroup(color = colors.background) {
                ListRow(apps.find { it.pkg == rule.pkg }?.label ?: rule.pkg ?: appString(R.string.all_apps),
                    detail = appString(R.string.rule_app_hint), icon = Icons.Outlined.Apps, onClick = { choose = !choose },
                    trailing = { Icon(if (choose) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null) })
            }
            if (choose) {
                SearchBox(query, appString(R.string.find_app)) { query = it }
                val found = apps.filter { it.label.contains(query, true) }
                LazyColumn(Modifier.heightIn(max = 180.dp)) {
                    item {
                        RowGroup(Modifier.padding(bottom = 8.dp), color = colors.background) {
                            ListRow(appString(R.string.all_apps), onClick = { rule = rule.copy(pkg = null); choose = false })
                        }
                    }
                    items(found, key = { it.pkg }) { app ->
                        RowGroup(Modifier.padding(bottom = 4.dp), color = colors.background) {
                            ListRow(app.label, onClick = { rule = rule.copy(pkg = app.pkg); choose = false })
                        }
                    }
                }
            }
        }
        SubTitle(appString(R.string.what_to_do))
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).selectableGroup(), Arrangement.spacedBy(8.dp)) {
            listOf(Action.ALLOW, Action.SILENCE, Action.BLOCK).forEach { action ->
                ActionTile(action, rule.action == action, Modifier.weight(1f).testTag("sender-$action")) {
                    rule = rule.copy(action = action)
                }
            }
        }
        if (appAction != null && appAction != Action.ML && appAction != Action.DEFAULT && appAction != draft.action)
            Hint(appString(R.string.for_matches_this_rule_overrides_the) + actionName(appAction) + "».")
        SubTitle(appString(R.string.when_it_applies))
        OutlinedTextField(title, { title = it }, label = { Text(appString(R.string.title)) },
            modifier = Modifier.fillMaxWidth(), singleLine = true, shape = RoundedCornerShape(14.dp))
        if (!initial.inText) {
            OutlinedTextField(field, { field = it }, label = {
                Text(appString(R.string.content))
            }, modifier = Modifier.fillMaxWidth(), maxLines = 3, isError = !valid && field.text.isNotBlank(),
                shape = RoundedCornerShape(14.dp))
        }
        if (!field.selection.collapsed) {
            SoftButton(appString(R.string.keep_selection), Modifier.fillMaxWidth()) {
                field = TextFieldValue(field.text.substring(field.selection.min, field.selection.max))
            }
        }
        if (!initial.inText) {
            RuleMatches(db, draft, valid)
            if (field.text.isNotBlank()) MatchChoice(mode) { rule = rule.copy(contentMode = it.name) }
        }
        if (initial.inText) RuleMatches(db, draft, valid)
        if (initial.inText) RowGroup(color = colors.background) {
            ListRow(appString(R.string.also_search_message_text),
                trailing = { Checkbox(rule.inText, { rule = rule.copy(inText = it) }) })
        } else if (!valid && field.text.isNotBlank()) {
            Hint(if (mode == ContentMode.REGEX) appString(R.string.check_the_re_expression_up_to) else appString(R.string.check_the_condition))
        }
        if (duplicate != null) Hint(appString(R.string.this_condition_already_exists) + actionName(duplicate.action) +
            appString(R.string.the_older_rule_wins_a_tie))
        if (failed) Text(appString(R.string.couldn_t_save_the_rule), color = MaterialTheme.colorScheme.error)
    }
}

/** Shows every way to match the content at once and explains the selected one. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MatchChoice(current: ContentMode, choose: (ContentMode) -> Unit) {
    SubTitle(appString(R.string.how_to_match_content))
    // Slightly smaller touch areas keep the whole window on one screen.
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 40.dp) {
        FlowRow(Modifier.fillMaxWidth().selectableGroup(), Arrangement.spacedBy(8.dp)) {
            for (mode in ContentMode.entries) {
                FilterChip(current == mode, { choose(mode) }, { Text(mode.label) },
                    Modifier.testTag("match-${mode.name}"), shape = RoundedCornerShape(14.dp))
            }
        }
    }
    Hint(appString(when (current) {
        ContentMode.PHRASE -> R.string.match_phrase_hint
        ContentMode.ANY -> R.string.match_any_hint
        ContentMode.ALL -> R.string.match_all_hint
        ContentMode.PREFIX -> R.string.match_start_hint
        ContentMode.EXCLUDE -> R.string.match_exclude_hint
        ContentMode.REGEX -> R.string.match_regex_hint
    }))
}

/** Shows which saved notifications the draft would match and updates after every change. */
@Composable
private fun RuleMatches(db: Db, draft: SenderRule, valid: Boolean) {
    // The checked draft is kept with its result, because the next one may already be running.
    var result by remember { mutableStateOf<Pair<SenderRule, RulePreview>?>(null) }
    var error by remember { mutableStateOf(false) }
    var expanded by remember { mutableStateOf(false) }
    LaunchedEffect(draft, valid) {
        error = false
        if (!valid) {
            result = null
            return@LaunchedEffect
        }
        delay(350)
        try {
            result = draft to withContext(Dispatchers.Default) { previewRule(db, draft) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            result = null
            error = true
        }
    }
    if (error) Hint(appString(R.string.couldn_t_test_the_rule))
    result?.let { (checked, p) ->
        val found = p.total > 0
        RowGroup(color = MaterialTheme.colorScheme.background) {
            ListRow(if (found) appString(R.string.past_matches, p.total) else appString(R.string.no_past_matches),
                detail = if (!found) "" else if (expanded) appString(R.string.hide_matches) else appString(R.string.view_matches),
                icon = if (found) Icons.Outlined.CheckCircle else Icons.Outlined.Info,
                tint = if (found) actionColor(Action.ALLOW) else MaterialTheme.colorScheme.onSurfaceVariant,
                onClick = if (found) ({ expanded = !expanded }) else null,
                trailing = if (found) ({ Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null) }) else null)
            if (found && expanded) p.examples.forEach { (record, winner) ->
                Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 9.dp)) {
                    Text(record.appLabel + " · " + record.title, style = MaterialTheme.typography.titleSmall)
                    Text(record.text, style = MaterialTheme.typography.bodySmall, maxLines = 3)
                    Hint(actionName(winner.action) + " · " + if (winner == checked) appString(R.string.this_rule) else winner.explanation())
                }
            }
        }
        if (expanded && p.total > p.examples.size) Hint(appString(R.string.latest_matches, p.examples.size))
        if (p.loses > 0) Hint(appString(R.string.another_rule_takes_priority_in_cases, p.loses))
        if (p.overrides > 0) Hint(appString(R.string.this_rule_changes_the_outcome_of, p.overrides))
    }
}
