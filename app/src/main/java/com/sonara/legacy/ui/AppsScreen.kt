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
import androidx.compose.runtime.rememberCoroutineScope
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

private data class AppEntry(val pkg: String, val label: String, val system: Boolean)

/** Load the app list once per process. */
private object AppListCache {
    @Volatile var apps: List<AppEntry>? = null
}

@Composable
fun AppsScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val db = remember { Db.get(context) }
    val scope = rememberCoroutineScope()
    val rules by remember(db) { db.ruleDao().appRules() }.collectAsState(initial = emptyList())
    val ruleMap = remember(rules) { rules.associateBy { it.pkg } }

    var apps by remember { mutableStateOf<List<AppEntry>>(emptyList()) }
    var query by rememberSaveable { mutableStateOf("") }
    var menuFor by remember { mutableStateOf<String?>(null) }

    val prefs = remember { com.sonara.legacy.data.Prefs.get(context) }
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    val changed = remember { androidx.compose.runtime.mutableStateMapOf<String, String>() }
    var filter by rememberSaveable { mutableStateOf("all") }
    DisposableEffect(Unit) { onDispose { Sounder.stopPreview() } }
    fun sound(pkg: String) = changed[pkg] ?: prefs.appSound(pkg)
    editing?.let { pkg ->
        AppSoundDialog(
            pkg = pkg,
            label = apps.firstOrNull { it.pkg == pkg }?.label ?: pkg,
            initial = prefs.appSound(pkg),
            onDismiss = { editing = null },
            onSave = { uri ->
                prefs.setAppSound(pkg, uri)
                changed[pkg] = uri
                editing = null
            },
        )
    }

    LaunchedEffect(Unit) {
        apps = AppListCache.apps ?: withContext(Dispatchers.IO) {
            val pm = context.packageManager
            pm.getInstalledApplications(0)
                .filter { it.packageName != context.packageName }
                .map {
                    AppEntry(
                        it.packageName,
                        pm.getApplicationLabel(it).toString(),
                        (it.flags and ApplicationInfo.FLAG_SYSTEM) != 0,
                    )
                }
                .sortedBy { it.label.lowercase() }
        }.also { AppListCache.apps = it }
    }

    val sounds = remember(apps, changed.toMap()) { apps.associate { it.pkg to sound(it.pkg) } }
    val visible = remember(apps, sounds, filter, ruleMap, query) {
        apps.filter { app ->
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
            NotificationPermissions(onlyMissing = true)
            SearchBox(query, "Назва або пакет") { query = it }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("all" to "Усі", "custom" to "Свій звук", Action.SILENCE to "Без звуку",
                    Action.BLOCK to "Заблоковані").forEach { (key, title) ->
                    FilterChip(filter == key, { filter = key }, { Text(title) }, shape = MaterialTheme.shapes.large)
                }
            }
        }
        if (visible.isEmpty()) item {
            Text(if (apps.isEmpty()) "Завантаження…" else "Немає застосунків за цим фільтром")
        }
        items(visible, key = { it.pkg }) { app ->
            val action = ruleMap[app.pkg]?.action ?: Action.DEFAULT
            val uri = sounds[app.pkg].orEmpty()
            val name = if (uri.isBlank()) "Загальний звук" else {
                val title by produceState("Свій звук", uri) {
                    value = withContext(Dispatchers.IO) { ringName(context, uri, false) }
                }
                title
            }
            Surface(shape = MaterialTheme.shapes.medium) {
                Column {
                    Row(Modifier.fillMaxWidth().clickable { menuFor = app.pkg }.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        AppIcon(app.pkg, context, 42)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(app.label, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(app.pkg, style = MaterialTheme.typography.labelSmall, maxLines = 1,
                                color = MaterialTheme.colorScheme.onSurfaceVariant, overflow = TextOverflow.Ellipsis)
                        }
                        ActionChip(action)
                        Icon(Icons.Outlined.ExpandMore, "Дія для сповіщень")
                    }
                    HorizontalDivider(Modifier.padding(horizontal = 14.dp), color = MaterialTheme.colorScheme.surfaceVariant)
                    Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = {
                            if (!Sounder.testNotif(context, uri)) android.widget.Toast.makeText(context,
                                "Не вдалося відтворити звук", android.widget.Toast.LENGTH_SHORT).show()
                        }) { Icon(Icons.Outlined.PlayCircle, "Слухати або зупинити", tint = MaterialTheme.colorScheme.primary) }
                        Row(Modifier.weight(1f).testTag("editTone").clickable {
                            Sounder.stopPreview()
                            editing = app.pkg
                        }.padding(vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 1,
                                overflow = TextOverflow.Ellipsis, color = if (uri.isBlank())
                                    MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary)
                            Icon(Icons.Outlined.Edit, "Змінити звук", Modifier.padding(horizontal = 8.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    DropdownMenu(expanded = menuFor == app.pkg, onDismissRequest = { menuFor = null }) {
                        listOf(Action.DEFAULT, Action.ALLOW, Action.SILENCE, Action.BLOCK, Action.ML).forEach { a ->
                            DropdownMenuItem(
                                text = { Text(actionName(a)) },
                                onClick = {
                                    menuFor = null
                                    scope.launch {
                                        if (a == Action.DEFAULT) db.ruleDao().deleteAppRule(app.pkg)
                                        else db.ruleDao().upsertAppRule(AppRule(app.pkg, app.label, a))
                                        com.sonara.legacy.service.NotifierListener.requestSweep()
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}
