package com.sonara.app.ui


import com.sonara.app.AppLanguage.string as appString
import com.sonara.app.R
import androidx.compose.ui.graphics.Color
import android.content.pm.ApplicationInfo
import com.sonara.app.logic.LearningState
import com.sonara.app.logic.learningFlow
import kotlinx.coroutines.flow.combine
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
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import com.sonara.app.service.Sounder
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
import com.sonara.app.data.Action
import com.sonara.app.data.AppRule
import com.sonara.app.data.Db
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
    val rules by remember(db) { db.ruleDao().appRules() }.collectAsState(initial = null)
    val ruleMap = remember(rules) { rules.orEmpty().associateBy { it.pkg } }

    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var blocked by remember { mutableStateOf<Pair<AppEntry, AppRule?>?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var source by rememberSaveable { mutableStateOf("installed") }

    val apps = rememberApplications(source == "installed")
    val counts by remember(db) { db.notifDao().sources() }.collectAsState(initial = emptyList())
    val learning by remember(db) {
        combine(learningFlow(db), db.notifDao().mlRuns()) { snapshot, runs ->
            val countsByApp = runs.associate { it.pkg to it.confident }
            snapshot.examples.keys.associateWith { snapshot.state(it, countsByApp[it] ?: 0) }
        }
    }.collectAsState(initial = null)
    val totals = remember(counts) { counts.associate { it.pkg to it.total } }
    val sorting = remember { context.getSharedPreferences("sonara", 0) }
    var byActivity by rememberSaveable { mutableStateOf(sorting.getBoolean("byActivity", false)) }
    var activeOnly by rememberSaveable { mutableStateOf(sorting.getBoolean("activeOnly", false)) }
    var options by remember { mutableStateOf(false) }
    val prefs = remember { com.sonara.app.data.Prefs.get(context) }
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    val changed = remember { androidx.compose.runtime.mutableStateMapOf<String, String>() }
    var filter by rememberSaveable { mutableStateOf("all") }
    DisposableEffect(Unit) { onDispose { Sounder.stopPreview() } }
    fun sound(pkg: String) = changed[pkg] ?: prefs.appSound(pkg)
    if (rules != null) editing?.let { pkg ->
        val app = apps.firstOrNull { it.pkg == pkg } ?: return@let
        val initialAction = ruleMap[pkg]?.action ?: Action.ML
        AppSoundDialog(
            pkg = pkg,
            label = app.label,
            initialAction = initialAction,
            initial = prefs.appSound(pkg),
            onDismiss = { editing = null },
            onSave = { uri, action ->
                if (action != null) {
                    blocked = if (action == Action.BLOCK) app to ruleMap[pkg] else null
                    saveAppRule(db, pkg, app.label, action)
                }
                prefs.setAppSound(pkg, uri)
                changed[pkg] = uri
            },
        )
    }

    val sounds = remember(apps, changed.toMap()) { apps.associate { it.pkg to sound(it.pkg) } }
    val visible = remember(apps, sounds, filter, ruleMap, query, source, totals, byActivity, activeOnly) {
        apps.filter { app ->
            if (activeOnly && app.pkg !in totals) return@filter false
            if ((source == "system" && !app.system) || (source == "installed" && app.system)) return@filter false
            val matches = when (filter) {
                "custom" -> !sounds[app.pkg].isNullOrBlank()
                "all" -> true
                else -> ruleMap[app.pkg]?.action == filter
            }
            matches && (app.label.contains(query, true) || app.pkg.contains(query, true))
        }.sortedWith(compareByDescending<AppEntry> { ruleMap.containsKey(it.pkg) || !sounds[it.pkg].isNullOrBlank() }
            .thenByDescending { if (byActivity) totals[it.pkg] ?: 0 else 0 }
            .thenBy { it.system })
    }

    LazyColumn(modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)) {
        item {
            PageTitle(appString(R.string.apps))
            Row(verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.foundation.layout.Box(Modifier.weight(1f)) {
                    SearchBox(query, appString(R.string.search_apps)) { query = it }
                }
                androidx.compose.foundation.layout.Box {
                    FilledTonalIconButton(onClick = { options = true }) {
                        Icon(Icons.Outlined.Tune, appString(R.string.sorting_and_visibility))
                    }
                    DropdownMenu(options, onDismissRequest = { options = false }) {
                        DropdownMenuItem(text = { Text(appString(R.string.by_notification_count)) },
                            leadingIcon = { Checkbox(byActivity, null) }, onClick = {
                                byActivity = !byActivity
                                sorting.edit().putBoolean("byActivity", byActivity).apply()
                            })
                        DropdownMenuItem(text = { Text(appString(R.string.only_apps_with_notifications)) },
                            leadingIcon = { Checkbox(activeOnly, null) }, onClick = {
                                activeOnly = !activeOnly
                                sorting.edit().putBoolean("activeOnly", activeOnly).apply()
                            })
                    }
                }
            }
            ChoiceRow(listOf("installed" to appString(R.string.installed), "system" to appString(R.string.system_apps), "all" to appString(R.string.label_all)),
                source, "source") { source = it }
            ChoiceRow(listOf("all" to appString(R.string.label_all), "custom" to appString(R.string.custom_sound), Action.SILENCE to appString(R.string.action_quiet),
                Action.BLOCK to appString(R.string.filter_block)), filter, "filter") { filter = it }
        }
        blocked?.let { (app, previous) ->
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(appString(R.string.app_blocked, app.label), Modifier.weight(1f))
                    androidx.compose.material3.FilledTonalButton(onClick = {
                        blocked = null
                        scope.launch {
                            if (previous == null) db.ruleDao().deleteAppRule(app.pkg)
                            else db.ruleDao().upsertAppRule(previous)
                            com.sonara.app.service.NotifierListener.requestSweep()
                        }
                    }) { Text(appString(R.string.cancel)) }
                }
            }
        }
        if (visible.isEmpty()) item {
            SettingsGroup {
                Text(if (apps.isEmpty()) appString(R.string.loading) else appString(R.string.no_apps_match_this_filter))
                if (apps.isNotEmpty()) Hint(appString(R.string.select_all_or_change_your_search))
            }
        }
        items(visible, key = { it.pkg }, contentType = { "application" }) { app ->
            val action = ruleMap[app.pkg]?.action ?: Action.ML
            var muted by remember(editing, app.pkg) { mutableLongStateOf(prefs.mutedUntil(app.pkg)) }
            LaunchedEffect(muted) {
                if (muted > 0) {
                    kotlinx.coroutines.delay((muted - System.currentTimeMillis()).coerceAtLeast(0L))
                    muted = 0
                }
            }
            val uri = sounds[app.pkg].orEmpty()
            val name = if (uri.isBlank()) appString(R.string.default_sound) else {
                var title by remember(uri) { mutableStateOf(appString(R.string.custom_sound)) }
                LaunchedEffect(uri) {
                    title = withContext(Dispatchers.IO) { ringName(context, uri, false) }
                }
                title
            }
            Surface(shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth().testTag("editTone"),
                onClick = {
                    Sounder.stopPreview()
                    editing = app.pkg
                }) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        AppIcon(app.pkg, context, 32)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(app.label, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (action == Action.ML && learning != null) {
                                val state = learning?.get(app.pkg) ?: LearningState.EMPTY
                                Text(state.title, style = MaterialTheme.typography.labelSmall, color = when (state) {
                                    LearningState.EMPTY -> MaterialTheme.colorScheme.onSurfaceVariant
                                    LearningState.LEARNING -> if (LocalDark.current)
                                        Color(0xFFFFC44D) else Color(0xFF865500)
                                    LearningState.CONFIDENT -> actionColor(Action.ALLOW)
                                })
                            }
                            if (byActivity) Text(appString(R.string.notification_count, totals[app.pkg] ?: 0), style = MaterialTheme.typography.labelSmall)
                            if (uri.isNotBlank() && action != Action.BLOCK && action != Action.SILENCE)
                                Text(name, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (muted > 0 && action != Action.BLOCK) ActionChip(Action.SILENCE, "◷ ") else ActionChip(action)
                        if (action != Action.BLOCK && action != Action.SILENCE)
                            TonePlayer("list-${app.pkg}", uri.ifBlank { prefs.notifSoundUri }, compact = true)
                        else Spacer(Modifier.width(8.dp))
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
                .filter { it.packageName != context.packageName && !com.sonara.app.logic.isSonaraQa(it.packageName) }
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

internal suspend fun saveAppRule(db: Db, pkg: String, label: String, action: String) {
    val dao = db.ruleDao()
    if (action == Action.ML) dao.deleteAppRule(pkg)
    else dao.upsertAppRule(AppRule(pkg, label, action, dao.appRule(pkg)?.hits ?: 0))
    com.sonara.app.service.NotifierListener.requestSweep()
}
