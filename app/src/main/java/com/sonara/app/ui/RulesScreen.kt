package com.sonara.app.ui

import com.sonara.app.AppLanguage.string as appString
import com.sonara.app.R
import androidx.compose.foundation.clickable
import com.sonara.app.logic.*
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.foundation.background
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import com.sonara.app.data.Action
import com.sonara.app.data.Db
import com.sonara.app.data.SenderRule
import kotlinx.coroutines.launch

@Composable
fun RulesScreen(modifier: Modifier = Modifier, onArchive: () -> Unit = {}) {
    val context = LocalContext.current
    val db = remember { Db.get(context) }
    val scope = rememberCoroutineScope()

    val apps = rememberApplications()
    val names = remember(apps) { apps.associate { it.pkg to it.label } }
    var pendingDelete by remember { mutableStateOf<Long?>(null) }
    pendingDelete?.let { id ->
        ConfirmDialog(appString(R.string.delete_rule), appString(R.string.future_notifications_or_calls_will_be),
            { pendingDelete = null }) {
            pendingDelete = null
            scope.launch {
                db.ruleDao().deleteSenderRule(id)
                com.sonara.app.service.NotifierListener.requestSweep()
            }
        }
    }
    val senderRules by remember(db) { db.ruleDao().senderRules() }.collectAsState(initial = emptyList())

    var editing by remember { mutableStateOf<SenderRule?>(null) }

    LazyColumn(modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        item {
            PageTitle(appString(R.string.rules))
            Hint(appString(R.string.priority_content_title_app_ml))
            if (senderRules.isEmpty()) {
                Spacer(Modifier.padding(top = 12.dp))
                SettingsGroup {
                    Text(appString(R.string.no_notification_rules), style = MaterialTheme.typography.titleMedium)
                    Hint(appString(R.string.label_notifications_to_train_ml))
                    OutlinedButton(onClick = onArchive) { Text(appString(R.string.go_to_notifications)) }
                }
            }
            Text(appString(R.string.content_and_titles), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(vertical = 12.dp))
        }
        item {
            OutlinedButton(onClick = { editing = SenderRule(pkg = null, pattern = "", inText = false,
                action = Action.SILENCE) }) { Text(appString(R.string.create_rule)) }
        }

        items(senderRules.sortedWith(ruleOrder), key = { "s${it.id}" }) { r ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.background(MaterialTheme.colorScheme.surface, MaterialTheme.shapes.medium).clickable { editing = r }.padding(12.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(r.explanation().substringBeforeLast("\n"), fontWeight = FontWeight.SemiBold, maxLines = 3)
                    Text(
                        (r.pkg?.let { names[it] ?: appString(R.string.uninstalled_app) } ?: appString(R.string.any_app)) +
                                appString(R.string.edit) +
                                appString(R.string.rule_hits, r.hits),
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
                ActionChip(r.action)
                IconButton(onClick = { pendingDelete = r.id }) {
                    Icon(Icons.Filled.Delete, contentDescription = appString(R.string.delete))
                }
            }
            Spacer(Modifier.padding(bottom = 8.dp))
        }
    }

    editing?.let { rule ->
        val name = if (rule.id == 0L) null else rule.pkg?.let(names::get)
        RuleEditor(rule, fixedAppName = name) { editing = null }
    }
}
