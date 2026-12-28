package com.sonara.app.ui


import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
import androidx.compose.material3.*
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import com.sonara.app.service.Sounder
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.itemsIndexed

internal data class AppEntry(val pkg: String, val label: String, val system: Boolean)

/** The last loaded app list, shown while it reloads. */
private object AppListCache {
    @Volatile var apps: List<AppEntry>? = null
}

@Composable
fun AppsScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val db = remember { Db.get(context) }
    val rules by remember(db) { db.ruleDao().appRules() }.collectAsStateWithLifecycle(initialValue = null)
    val ruleMap = remember(rules) { rules.orEmpty().associateBy { it.pkg } }

    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var blocked by remember { mutableStateOf<Pair<AppEntry, AppRule?>?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var source by rememberSaveable { mutableStateOf("installed") }

    val apps = rememberApplications(source == "installed")
    val counts by remember(db) { db.notifDao().sources() }.collectAsStateWithLifecycle(initialValue = emptyList())
    val background = !LocalAppearance.current.hideBackground
    val learning by remember(db, background) {
        combine(learningFlow(db, background), db.notifDao().mlRuns()) { snapshot, runs ->
            val countsByApp = runs.associate { it.pkg to it.confident }
            snapshot.examples.keys.associateWith { snapshot.state(it, countsByApp[it] ?: 0) }
        }
    }.collectAsStateWithLifecycle(initialValue = null)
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
            detail = appString(R.string.notification_count, totals[pkg] ?: 0),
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

    val filtered = source != "installed" || filter != "all" || activeOnly
    val sourceOptions = listOf("installed" to appString(R.string.installed), "system" to appString(R.string.system_apps),
        "all" to appString(R.string.label_all))
    val filterOptions = listOf("all" to appString(R.string.label_all), "custom" to appString(R.string.custom_sound),
        Action.SILENCE to appString(R.string.action_quiet), Action.BLOCK to appString(R.string.filter_block))
    fun resetFilters() {
        source = "installed"
        filter = "all"
        activeOnly = false
        sorting.edit().putBoolean("activeOnly", false).apply()
    }
    if (options) Sheet(appString(R.string.filters), { options = false }, footer = {
        ButtonRow {
            PlainButton(appString(R.string.reset), Modifier.weight(1f)) { resetFilters() }
            MainButton(appString(R.string.show_count, visible.size), Modifier.weight(1f)) { options = false }
        }
    }) {
        SubTitle(appString(R.string.apps))
        ChoiceRow(sourceOptions, source, "source") { source = it }
        SubTitle(appString(R.string.show_only))
        ChoiceRow(filterOptions, filter, "filter") { filter = it }
        RowGroup(color = MaterialTheme.colorScheme.background) {
            SwitchRow(appString(R.string.by_notification_count), byActivity) {
                byActivity = it
                sorting.edit().putBoolean("byActivity", byActivity).apply()
            }
            SwitchRow(appString(R.string.only_apps_with_notifications), activeOnly) {
                activeOnly = it
                sorting.edit().putBoolean("activeOnly", activeOnly).apply()
            }
        }
    }

    val resumed = rememberResumeCount()
    val row: @Composable (AppEntry, Boolean, Boolean) -> Unit = { app, first, last ->
        val action = ruleMap[app.pkg]?.action ?: Action.ML
        var muted by remember(editing, app.pkg) { mutableLongStateOf(prefs.mutedUntil(app.pkg)) }
        LaunchedEffect(muted, resumed) { // The delay stops while the phone sleeps
            if (muted > 0) {
                kotlinx.coroutines.delay((muted - System.currentTimeMillis()).coerceAtLeast(0L))
                muted = 0
            }
        }
        val uri = sounds[app.pkg].orEmpty()
        val name = if (uri.isBlank()) appString(R.string.default_sound) else {
            var title by remember(uri) { mutableStateOf(appString(R.string.custom_sound)) }
            LaunchedEffect(uri) {
                title = withContext(Dispatchers.IO) { ringName(context, uri) }
            }
            title
        }
        GroupedItem(first, last) {
            Row(Modifier.fillMaxWidth().testTag("editTone").clickable {
                Sounder.stopPreview()
                editing = app.pkg
            }.padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp).heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically) {
                AppIcon(app.pkg, context, 36)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(app.label, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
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
                val silenced = muted > 0 && action != Action.BLOCK
                val shown = if (silenced) Action.SILENCE else action
                val color = actionColor(shown)
                Spacer(Modifier.width(8.dp))
                Icon(if (silenced) Icons.Outlined.NotificationsPaused else actionIcon(shown), null, Modifier.size(16.dp), tint = color)
                Spacer(Modifier.width(4.dp))
                Text(actionName(shown), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = color)
                if (action != Action.BLOCK && action != Action.SILENCE)
                    TonePlayer("list-${app.pkg}", uri.ifBlank { prefs.notifSoundUri }, compact = true)
                else Spacer(Modifier.width(12.dp))
            }
        }
    }

    // The sort order already puts configured apps first, so the sections keep it.
    val (configured, others) = visible.partition { ruleMap.containsKey(it.pkg) || !sounds[it.pkg].isNullOrBlank() }

    Column(modifier.fillMaxSize().padding(horizontal = 14.dp)) {
    // Outside the list, so it is visible at any scroll position.
    blocked?.let { (app, previous) ->
        RowGroup(Modifier.padding(bottom = 8.dp)) {
            ListRow(appString(R.string.app_blocked, app.label)) {
                SoftButton(appString(R.string.cancel)) {
                    blocked = null
                    scope.launch {
                        if (previous == null) db.ruleDao().deleteAppRule(app.pkg)
                        else db.ruleDao().upsertAppRule(previous)
                        com.sonara.app.service.NotifierListener.requestSweep()
                    }
                }
            }
        }
    }
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.weight(1f)) {
                    SearchBox(query, appString(R.string.search_apps)) { query = it }
                }
                val colors = MaterialTheme.colorScheme
                FilledIconButton(onClick = { options = true }, modifier = Modifier.size(48.dp),
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = if (filtered) colors.primaryContainer else colors.surface,
                        contentColor = if (filtered) colors.onPrimaryContainer else colors.onSurfaceVariant)) {
                    Icon(Icons.Outlined.Tune, appString(R.string.sorting_and_visibility))
                }
            }
            if (filtered) Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f).padding(start = 4.dp)) {
                    Hint(listOfNotNull(
                        sourceOptions.first { it.first == source }.second.takeIf { source != "installed" },
                        filterOptions.first { it.first == filter }.second.takeIf { filter != "all" },
                        appString(R.string.only_apps_with_notifications).takeIf { activeOnly },
                    ).joinToString(" · "))
                }
                TextButton(onClick = { resetFilters() }) { Text(appString(R.string.reset_filters)) }
            }
            Spacer(Modifier.height(8.dp))
        }
        if (visible.isEmpty()) item {
            SettingsGroup {
                Text(if (apps.isEmpty()) appString(R.string.loading) else appString(R.string.no_apps_match_this_filter))
                if (apps.isNotEmpty()) Hint(appString(R.string.select_all_or_change_your_search))
            }
        }
        for ((title, list) in listOf(R.string.configured_by_you to configured, R.string.other_apps to others)) {
            if (list.isEmpty()) continue
            if (configured.isNotEmpty()) item(key = "section-$title") {
                Box(Modifier.padding(bottom = 8.dp)) { SubTitle(appString(title)) }
            }
            itemsIndexed(list, key = { _, app -> app.pkg }, contentType = { _, _ -> "application" }) { i, app ->
                row(app, i == 0, i == list.lastIndex)
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }
    }
}

/** Shows the cached list at once and reloads it each time, because the process lives for days. */
@Composable
internal fun rememberApplications(installedOnly: Boolean = false): List<AppEntry> {
    val context = LocalContext.current
    var apps by remember { mutableStateOf(AppListCache.apps.orEmpty()) }
    LaunchedEffect(Unit) {
        apps = withContext(Dispatchers.IO) {
            val pm = context.packageManager
            pm.getInstalledApplications(0).asSequence()
                .filter { it.packageName != context.packageName && !com.sonara.app.logic.isSonaraQa(it.packageName) }
                .map {
                    AppEntry(it.packageName, pm.getApplicationLabel(it).toString(),
                        (it.flags and ApplicationInfo.FLAG_SYSTEM) != 0)
                }
                .sortedBy { it.label.lowercase() }.toList()
        }
        AppListCache.apps = apps
    }
    return remember(apps, installedOnly) { if (installedOnly) apps.filterNot { it.system } else apps }
}

internal suspend fun saveAppRule(db: Db, pkg: String, label: String, action: String) {
    val dao = db.ruleDao()
    if (action == Action.ML) dao.deleteAppRule(pkg)
    else dao.upsertAppRule(AppRule(pkg, label, action, dao.appRule(pkg)?.hits ?: 0))
    com.sonara.app.service.NotifierListener.requestSweep()
}
