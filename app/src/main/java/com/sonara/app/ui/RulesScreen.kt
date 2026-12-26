package com.sonara.app.ui

import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.sonara.app.data.Action
import com.sonara.app.data.Db
import com.sonara.app.data.SenderRule
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.ui.text.style.TextOverflow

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
    val senderRules by remember(db) { db.ruleDao().senderRules() }.collectAsStateWithLifecycle(initialValue = emptyList())

    var editing by remember { mutableStateOf<SenderRule?>(null) }

    val sorted = senderRules.sortedWith(ruleOrder)
    LazyColumn(modifier.fillMaxSize().padding(horizontal = 14.dp)) {
        item {
            Column(Modifier.padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                MainButton(appString(R.string.create_rule), Modifier.fillMaxWidth(), Icons.Outlined.Add) {
                    editing = SenderRule(pkg = null, pattern = "", inText = false, action = Action.SILENCE)
                }
                Box(Modifier.padding(horizontal = 4.dp)) { Hint(appString(R.string.priority_content_title_app_ml)) }
                if (senderRules.isEmpty()) SettingsGroup {
                    Text(appString(R.string.no_notification_rules), style = MaterialTheme.typography.titleMedium)
                    Hint(appString(R.string.label_notifications_to_train_ml))
                    SoftButton(appString(R.string.go_to_notifications), onClick = onArchive)
                }
                else SubTitle(appString(R.string.content_and_titles))
            }
        }
        itemsIndexed(sorted, key = { _, r -> "s${r.id}" }) { i, r ->
            GroupedItem(first = i == 0, last = i == sorted.lastIndex) {
                Row(Modifier.fillMaxWidth().clickable { editing = r }.padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ActionBadge(r.action)
                    Column(Modifier.weight(1f)) {
                        Text(r.explanation().substringBeforeLast("\n"), style = MaterialTheme.typography.titleSmall,
                            maxLines = 3, overflow = TextOverflow.Ellipsis)
                        Hint((r.pkg?.let { names[it] ?: appString(R.string.uninstalled_app) } ?: appString(R.string.any_app)) +
                            appString(R.string.rule_hits, r.hits))
                    }
                    IconButton(onClick = { pendingDelete = r.id }) {
                        Icon(Icons.Outlined.Delete, contentDescription = appString(R.string.delete),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }

    editing?.let { rule ->
        val name = if (rule.id == 0L) null else rule.pkg?.let(names::get)
        RuleEditor(rule, fixedAppName = name) { editing = null }
    }
}
