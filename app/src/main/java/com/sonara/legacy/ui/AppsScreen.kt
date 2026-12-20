package com.sonara.legacy.ui

import android.content.pm.ApplicationInfo
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import com.sonara.legacy.service.Sounder
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sonara.legacy.data.Action
import com.sonara.legacy.data.AppRule
import com.sonara.legacy.data.Db
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class AppEntry(val pkg: String, val label: String, val system: Boolean)

/** Load the app list once per process. */
private object AppListCache {
    @Volatile var installed: List<AppEntry>? = null
    @Volatile var apps: List<AppEntry>? = null
}

@Composable
fun AppsScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val db = remember { Db.get(context) }
    val rules by remember(db) { db.ruleDao().appRules() }.collectAsState(initial = emptyList())
    val ruleMap = remember(rules) { rules.associateBy { it.pkg } }

    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var blocked by remember { mutableStateOf<Pair<AppEntry, AppRule?>?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var source by rememberSaveable { mutableStateOf("installed") }

    val apps = rememberApplications(source == "installed")
    val prefs = remember { com.sonara.legacy.data.Prefs.get(context) }
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    val changed = remember { androidx.compose.runtime.mutableStateMapOf<String, String>() }
    var filter by rememberSaveable { mutableStateOf("all") }
    DisposableEffect(Unit) { onDispose { Sounder.stopPreview() } }
    fun sound(pkg: String) = changed[pkg] ?: prefs.appSound(pkg)
    editing?.let { pkg ->
        val app = apps.firstOrNull { it.pkg == pkg } ?: return@let
        val initialAction = ruleMap[pkg]?.action ?: Action.DEFAULT
        AppSoundDialog(
            pkg = pkg,
            label = app.label,
            initialAction = initialAction,
            initial = prefs.appSound(pkg),
            onDismiss = { editing = null },
            onSave = { uri, action ->
                if (action != initialAction) {
                    blocked = if (action == Action.BLOCK) app to ruleMap[pkg] else null
                    if (action == Action.DEFAULT) db.ruleDao().deleteAppRule(pkg)
                    else db.ruleDao().upsertAppRule(AppRule(pkg, app.label, action, ruleMap[pkg]?.hits ?: 0))
                    com.sonara.legacy.service.NotifierListener.requestSweep()
                }
                prefs.setAppSound(pkg, uri)
                changed[pkg] = uri
                editing = null
            },
        )
    }

    val sounds = remember(apps, changed.toMap()) { apps.associate { it.pkg to sound(it.pkg) } }
    val visible = remember(apps, sounds, filter, ruleMap, query, source) {
        apps.filter { app ->
            if ((source == "system" && !app.system) || (source == "installed" && app.system)) return@filter false
            val matches = when (filter) {
                "custom" -> !sounds[app.pkg].isNullOrBlank()
                "all" -> true
                else -> ruleMap[app.pkg]?.action == filter
            }
            matches && (app.label.contains(query, true) || app.pkg.contains(query, true))
        }.sortedWith(compareByDescending<AppEntry> { ruleMap.containsKey(it.pkg) || !sounds[it.pkg].isNullOrBlank() }
            .thenBy { it.system })
    }

    LazyColumn(modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            PageTitle("Застосунки")
            SearchBox(query, "Пошук застосунків") { query = it }
            ChoiceRow(listOf("installed" to "Встановлені", "system" to "Системні", "all" to "Усі"),
                source, "source") { source = it }
            ChoiceRow(listOf("all" to "Усі", "custom" to "Свій звук", Action.SILENCE to "Тихо",
                Action.BLOCK to "Блок"), filter, "filter") { filter = it }
        }
        blocked?.let { (app, previous) ->
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Заблоковано · ${app.label}", Modifier.weight(1f))
                    TextButton(onClick = {
                        blocked = null
                        scope.launch {
                            if (previous == null) db.ruleDao().deleteAppRule(app.pkg)
                            else db.ruleDao().upsertAppRule(previous)
                            com.sonara.legacy.service.NotifierListener.requestSweep()
                        }
                    }) { Text("Скасувати") }
                }
            }
        }
        if (visible.isEmpty()) item {
            SettingsGroup {
                Text(if (apps.isEmpty()) "Завантаження…" else "Немає застосунків за цим фільтром")
                if (apps.isNotEmpty()) Hint("Виберіть «Усі» або змініть пошуковий запит.")
            }
        }
        items(visible, key = { it.pkg }, contentType = { "application" }) { app ->
            val action = ruleMap[app.pkg]?.action ?: Action.DEFAULT
            val uri = sounds[app.pkg].orEmpty()
            val name = if (uri.isBlank()) "Загальний звук" else {
                val title by produceState("Свій звук", uri) {
                    value = withContext(Dispatchers.IO) { ringName(context, uri, false) }
                }
                title
            }
            Surface(shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth().testTag("editTone"),
                onClick = {
                    Sounder.stopPreview()
                    editing = app.pkg
                }) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        AppIcon(app.pkg, context, 42)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(app.label, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(actionName(action), style = MaterialTheme.typography.bodyMedium, color = actionColor(action))
                            if (uri.isNotEmpty() && action != Action.BLOCK && action != Action.SILENCE) {
                                Text(name, style = MaterialTheme.typography.bodySmall, maxLines = 1,
                                    overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        Spacer(Modifier.width(6.dp))
                        if (action != Action.BLOCK && action != Action.SILENCE) {
                            IconButton(onClick = {
                                if (!Sounder.testNotif(context, uri)) android.widget.Toast.makeText(context,
                                    "Не вдалося відтворити звук", android.widget.Toast.LENGTH_SHORT).show()
                            }) {
                                Icon(Icons.Outlined.PlayCircle, "Слухати або зупинити", tint = MaterialTheme.colorScheme.primary)
                            }
                        } else {
                            Icon(Icons.Outlined.ChevronRight, "Налаштування", Modifier.padding(horizontal = 12.dp))
                        }
                    }
            }
        }
    }
}

@Composable
internal fun rememberApplications(installedOnly: Boolean = false): List<AppEntry> {
    val context = LocalContext.current
    var apps by remember(installedOnly) {
        mutableStateOf((if (installedOnly) AppListCache.installed else AppListCache.apps).orEmpty())
    }
    LaunchedEffect(installedOnly) {
        if (apps.isNotEmpty()) return@LaunchedEffect
        apps = withContext(Dispatchers.IO) {
            val pm = context.packageManager
            pm.getInstalledApplications(0).asSequence()
                .filter { it.packageName != context.packageName }
                .filter { !installedOnly || (it.flags and ApplicationInfo.FLAG_SYSTEM) == 0 }
                .map {
                    AppEntry(it.packageName, pm.getApplicationLabel(it).toString(),
                        (it.flags and ApplicationInfo.FLAG_SYSTEM) != 0)
                }
                .sortedBy { it.label.lowercase() }.toList()
        }
        if (installedOnly) AppListCache.installed = apps else AppListCache.apps = apps
    }
    return apps
}
