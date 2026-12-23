package com.sonara.app.ui

import com.sonara.app.AppLanguage.string as appString
import com.sonara.app.R
import com.sonara.app.AppLanguage
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Circle
import androidx.compose.material.icons.outlined.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.Dispatchers
import com.sonara.app.logic.ARCHIVE_LIMIT
import com.sonara.app.logic.SEARCH_PAGE
import com.sonara.app.logic.groupRepeats
import com.sonara.app.logic.learningFlow
import com.sonara.app.logic.matchesSearch
import com.sonara.app.logic.searchOlder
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
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.sonara.app.data.Action
import com.sonara.app.data.Db
import com.sonara.app.data.NotifRecord
import com.sonara.app.ml.Ml
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val timeFmt = SimpleDateFormat("HH:mm", Locale.ROOT)

internal fun reviewFlow(db: Db) = learningFlow(db).map { it.groups }

/** Calls are displayed and searched with localized text instead of their stored values. */
private fun NotifRecord.displayed(): NotifRecord = if (!isCall) this else copy(
    appLabel = appString(R.string.call),
    title = if (title in listOf("Прихований номер", "Hidden number", "")) appString(R.string.hidden_number) else title,
    text = appString(if (verdict == Action.BLOCK) R.string.blocked else R.string.allowed)
)

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class, ExperimentalCoroutinesApi::class)
@Composable
fun ArchiveScreen(modifier: Modifier = Modifier, review: Boolean = false, onClose: () -> Unit = {}) {
    val context = LocalContext.current
    val db = remember { Db.get(context) }
    val haptics = LocalHapticFeedback.current
    var verdict by remember { mutableStateOf<String?>(null) }
    var source by remember { mutableStateOf("all") }
    var days by remember { mutableStateOf(0) }
    var query by remember { mutableStateOf("") }
    var onlyCalls by remember { mutableStateOf(false) }
    var needsLabel by remember { mutableStateOf(false) }
    var onlyLabeled by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<List<NotifRecord>?>(null) }

    val calls = LocalAppearance.current.calls
    var quick by remember { mutableStateOf(false) }
    val since = if (days == 0) Long.MIN_VALUE else java.time.LocalDate.now().minusDays(days - 1L)
        .atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
    val pending by remember(db) { reviewFlow(db) }.collectAsState(initial = null)
    val pendingIds = remember(pending) {
        pending.orEmpty().asSequence().flatten().mapTo(hashSetOf()) { it.id }
    }
    val groups = if (review) pending else if (needsLabel) {
        remember(pending, verdict, since) {
            pending?.mapNotNull { group ->
                group.filter { it.postedAt >= since && (verdict == null || it.verdict == verdict) }.ifEmpty { null }
            }
        }
    } else {
        val search = query.trim()
        val flow = remember(db, verdict, since, onlyLabeled, calls, onlyCalls, search) {
            db.notifDao().filtered(verdict, null, since, onlyLabeled, calls, onlyCalls)
                .transformLatest { rows ->
                    emit(groupRepeats(rows))
                    if (search.isEmpty() || rows.size < ARCHIVE_LIMIT) return@transformLatest
                    // Show recent matches at once, then search the rest when typing pauses.
                    delay(250)
                    val older = searchOlder(rows.last().id, { it.displayed().matchesSearch(search) }) { before ->
                        db.notifDao().olderPage(verdict, since, onlyLabeled, calls, onlyCalls, before, SEARCH_PAGE)
                    }
                    if (older.isNotEmpty()) emit(groupRepeats(rows + older))
                }.flowOn(Dispatchers.Default)
        }
        // Keep the previous rows until Room emits for the new filter. Null means no result yet.
        flow.collectAsState(initial = null).value
    }
    val apps = if (source == "all") emptyList() else rememberApplications()
    val packages = remember(apps, source) {
        apps.filter { it.system == (source == "system") }.mapTo(hashSetOf()) { it.pkg }
    }
    // Search every member before choosing the visible row and the IDs to label.
    val members = remember(groups, query, source, packages) {
        val search = query.trim()
        groups.orEmpty().mapNotNull { group ->
            val first = group.first()
            if (source != "all" && (first.isCall || first.pkg !in packages)) return@mapNotNull null
            val rows = if (!first.isCall) group else listOf(first.displayed())
            if (search.isEmpty()) rows else rows.filter { it.matchesSearch(search) }.ifEmpty { null }
        }.associateBy { it.first().id }
    }
    val filtered = remember(members) { members.values.map { it.first() } }
    val byDay = remember(filtered) {
        val zone = java.time.ZoneId.systemDefault()
        filtered.groupBy { java.time.Instant.ofEpochMilli(it.postedAt).atZone(zone).toLocalDate() }
    }
    val day = remember {
        java.time.format.DateTimeFormatter.ofPattern("d MMMM yyyy", AppLanguage.locale)
    }

    val list = rememberLazyListState()
    var searching by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    val filters = listOf(source != "all", days != 0, onlyLabeled, onlyCalls, needsLabel).count { it }
    fun reset() {
        source = "all"
        days = 0
        needsLabel = false
        onlyLabeled = false
        onlyCalls = false
        verdict = null
        query = ""
        searching = false
    }
    LaunchedEffect(query, source, days, needsLabel, onlyCalls, onlyLabeled, verdict) { list.scrollToItem(0) }
    Box(modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().padding(horizontal = 10.dp)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(if (review) appString(R.string.predictions) else appString(R.string.notifications), Modifier.weight(1f),
                    style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                IconButton(onClick = { searching = !searching; query = "" }) {
                    Icon(if (searching) Icons.Outlined.Close else Icons.Outlined.Search, appString(R.string.search))
                }
                if (review) FilledTonalButton(onClick = onClose) { Text(appString(R.string.close)) }
                else {
                    if (filters > 0 || verdict != null || query.isNotBlank()) {
                        IconButton(onClick = { reset() }) { Icon(Icons.Outlined.RestartAlt, appString(R.string.reset_filters)) }
                    }
                    FilledTonalIconButton(onClick = { menu = true }) {
                        Icon(Icons.Outlined.Tune, appString(R.string.filters))
                    }
                }
            }
            if (searching) SearchBox(query, appString(R.string.search_notifications)) { query = it }
            if (!review) {
                val options = listOf("" to appString(R.string.label_all), Action.ALLOW to appString(R.string.action_sound), Action.SILENCE to appString(R.string.action_quiet), Action.BLOCK to appString(R.string.filter_block))
                ChoiceRow(options, verdict.orEmpty(), "verdict") { verdict = it.ifBlank { null } }
                Spacer(Modifier.height(6.dp))
            }
            if (menu) {
                AlertDialog(onDismissRequest = { menu = false }, title = { Text(appString(R.string.filters)) },
                    text = {
                        Column(Modifier.verticalScroll(rememberScrollState())) {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                for ((n, title) in listOf(0 to appString(R.string.all_time), 1 to appString(R.string.today), 7 to appString(R.string.days), 30 to appString(R.string.days_alt)))
                                    FilterChip(days == n, { days = n }, { Text(title) })
                            }
                            SwitchRow(appString(R.string.needs_a_label), needsLabel) {
                                needsLabel = it
                                if (it) { onlyLabeled = false; onlyCalls = false }
                            }
                            SwitchRow(appString(R.string.labeled), onlyLabeled) {
                                onlyLabeled = it
                                if (it) { needsLabel = false; onlyCalls = false }
                            }
                            if (calls) SwitchRow(appString(R.string.calls_only), onlyCalls) {
                                onlyCalls = it
                                if (it) { source = "all"; onlyLabeled = false; needsLabel = false }
                            }
                            ChoiceRow(listOf("all" to appString(R.string.label_all), "installed" to appString(R.string.installed), "system" to appString(R.string.system_apps)),
                                source, "source") {
                                source = it
                                if (it != "all") onlyCalls = false
                            }
                        }
                    },
                    dismissButton = { androidx.compose.material3.FilledTonalButton(onClick = {
                        reset()
                    }) { Text(appString(R.string.reset)) } },
                    confirmButton = { androidx.compose.material3.FilledTonalButton(onClick = { menu = false }) { Text(appString(R.string.show_count, filtered.size)) } })
            }
            if (review || needsLabel) Text(appString(R.string.one_label_applies_to_all_similar),
                style = MaterialTheme.typography.bodySmall)
            LazyColumn(Modifier.fillMaxSize(), state = list) {
                if (groups != null && filtered.isEmpty()) item {
                    SettingsGroup {
                        Text(when {
                            query.isNotBlank() -> appString(R.string.no_results)
                            needsLabel -> appString(R.string.no_notifications_to_label)
                            review -> appString(R.string.all_caught_up)
                            onlyLabeled -> appString(R.string.no_labels_yet)
                            onlyCalls -> appString(R.string.no_calls_yet)
                            else -> appString(R.string.no_notifications)
                        }, style = MaterialTheme.typography.titleMedium)
                        Hint(when {
                            query.isNotBlank() -> appString(R.string.change_your_search_or_filter)
                            onlyLabeled -> appString(R.string.open_a_notification_and_choose_a)
                            review || needsLabel -> appString(R.string.notifications_sonara_is_unsure_about_will)
                            onlyCalls -> appString(R.string.calls_android_sends_to_sonara_will)
                            else -> appString(R.string.new_notifications_will_appear_here_check)
                        })
                    }
                }
                byDay.forEach { (date, events) ->
                    item(key = date.toString()) {
                        val today = java.time.LocalDate.now()
                        Text(when (date) {
                            today -> appString(R.string.today)
                            today.minusDays(1) -> appString(R.string.yesterday)
                            else -> day.format(date)
                        }, Modifier.fillMaxWidth().padding(vertical = 6.dp), textAlign = TextAlign.Center,
                            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    items(events, key = { it.id }) { r ->
                        val group = members.getValue(r.id)
                        NotificationCard(r, group.size, group.any { it.id in pendingIds },
                            selected?.firstOrNull()?.id == r.id, Modifier.animateItem(), open = { longPress ->
                            quick = longPress
                            selected = group
                        })
                    }
                }
            }
        }
    }

    // Keep the original IDs even when editing moves a group out of the active filter.
    selected?.let { opened ->
        var group by remember(opened) { mutableStateOf(opened) }
        val r = group.first()
        val scope = rememberCoroutineScope()
        val messages = remember { SnackbarHostState() }
        var expanded by remember(r.id) { mutableStateOf(false) }
        val busy = remember(r.id) { mutableStateOf(false) }
        val appRules by remember(db) { db.ruleDao().appRules() }.collectAsState(initial = null)
        val appAction = appRules?.firstOrNull { it.pkg == r.pkg }?.action ?: Action.ML
        fun dismiss() {
            if (!busy.value) selected = null
        }

        fun label(action: String) {
            if (busy.value) return
            messages.currentSnackbarData?.dismiss()
            val rows = group
            val next = action.takeUnless { rows.all { it.userLabel == action } }
            busy.value = true
            scope.launch {
                try {
                    val (changed, updated) = updateLabels(db, rows, next)
                    group = updated
                    busy.value = false
                    if (changed == 0) return@launch
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    val result = messages.showSnackbar(
                        message = when {
                            next == null -> appString(R.string.labels_removed, changed)
                            changed == 1 -> appString(R.string.label_saved)
                            else -> appString(R.string.labeled_count, changed)
                        },
                        actionLabel = appString(R.string.undo), duration = SnackbarDuration.Short
                    )
                    if (result != SnackbarResult.ActionPerformed || busy.value || group != updated) return@launch
                    busy.value = true
                    group = updateLabels(db, rows, next, undo = true).second
                    busy.value = false
                } catch (_: android.database.SQLException) {
                    busy.value = false
                    android.widget.Toast.makeText(context, appString(R.string.couldn_t_save_label), android.widget.Toast.LENGTH_SHORT).show()
                }
            }
        }

        androidx.compose.ui.window.Dialog(onDismissRequest = ::dismiss) {
            AnimatedDialogSurface {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (!r.isCall) AppIcon(r.pkg, context, 28)
                        Text(r.appLabel, Modifier.weight(1f).padding(start = 8.dp),
                            style = MaterialTheme.typography.titleMedium, maxLines = 2)
                        ActionChip(r.verdict)
                        IconButton(onClick = ::dismiss, enabled = !busy.value, modifier = Modifier.testTag("close-notification")) {
                            Icon(Icons.Outlined.Close, appString(R.string.close))
                        }
                    }
                    if (!quick && (r.title.isNotBlank() || r.text.isNotBlank())) {
                        Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = MaterialTheme.shapes.medium) {
                            Column(Modifier.fillMaxWidth().heightIn(max = 112.dp)
                                .verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                if (r.title.isNotBlank()) Text(r.title, style = MaterialTheme.typography.titleSmall)
                                if (r.text.isNotBlank()) Text(r.text, style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    if (!r.isCall) {
                        if (!quick) NotificationSectionTitle(appString(R.string.train_ml), actionColor(Action.ML))
                        if (appAction != Action.ML && appAction != Action.DEFAULT)
                            Hint(appString(R.string.active_app_rule) + actionName(appAction))
                        if (group.size > 1) Hint(appString(R.string.apply_to_entire_group, group.size))
                        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            for (a in listOf(Action.ALLOW, Action.SILENCE, Action.BLOCK)) {
                                val color = actionColor(a)
                                Surface(selected = r.userLabel == a, enabled = !busy.value, onClick = { label(a) },
                                    modifier = Modifier.weight(1f).fillMaxHeight().testTag("label-$a"),
                                    shape = RoundedCornerShape(16.dp), color = color.copy(alpha = .12f), contentColor = color,
                                    border = if (r.userLabel == a) androidx.compose.foundation.BorderStroke(1.dp, color) else null) {
                                    Column(Modifier.heightIn(min = 74.dp).padding(vertical = 8.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                                        Icon(verdictIcon(a), null)
                                        Spacer(Modifier.height(5.dp))
                                        Text(actionName(a), style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center)
                                    }
                                }
                            }
                        }
                        SnackbarHost(messages)
                        if (r.userLabel != null) Hint(appString(R.string.tap_again_to_remove_label))
                        if (!quick) {
                            FilledTonalButton(enabled = !busy.value && appRules != null, onClick = {
                                expanded = !expanded
                            }, modifier = Modifier.fillMaxWidth()) {
                                Text(appString(R.string.app_settings), textAlign = TextAlign.Center)
                                Icon(if (expanded) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown, null)
                            }
                            if (expanded) {
                                NotificationSectionTitle(appString(R.string.for_all_notifications))
                                val prefs = com.sonara.app.data.Prefs.get(context)
                                AppSoundSettings(r.pkg, r.appLabel, prefs.appSound(r.pkg), appAction, busy, showMute = false) { uri, action ->
                                    if (action != null) saveAppRule(db, r.pkg, r.appLabel, action)
                                    prefs.setAppSound(r.pkg, uri)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private suspend fun updateLabels(
    db: Db, rows: List<NotifRecord>, next: String?, undo: Boolean = false,
): Pair<Int, List<NotifRecord>> = kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
    val result = db.withTransaction {
        val dao = db.notifDao()
        val batches = rows.map { it.id }.chunked(500)
        val changes = if (!undo) batches.sumOf { dao.labelMany(it, next) }
        else rows.groupBy { it.userLabel to it.correctedAfter }.entries.sumOf { (prior, records) ->
            records.chunked(500).sumOf { batch ->
                dao.undoLabels(batch.map { it.id }, next, prior.first, prior.second)
            }
        }
        // Never reload stale cached tokens if the last label disappears before retraining.
        if (changes > 0 && (next == null || undo)) db.bayesDao().clear()
        val states = batches.flatMap { dao.labelStates(it) }.associateBy { it.id }
        changes to rows.map { row ->
            val state = states[row.id]
            row.copy(userLabel = state?.userLabel, correctedAfter = state?.correctedAfter)
        }
    }
    if (result.first > 0) Ml.rebuildAsync(db)
    result
}

@Composable
internal fun NotificationSectionTitle(text: String, color: Color = MaterialTheme.colorScheme.primary) {
    Row(Modifier.fillMaxWidth().padding(top = 5.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(text, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold, color = color)
        HorizontalDivider(Modifier.weight(1f), color = color.copy(alpha = .25f))
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun NotificationCard(r: NotifRecord, count: Int, pending: Boolean, selected: Boolean, modifier: Modifier, open: (Boolean) -> Unit) {
    val context = LocalContext.current
    val compact = LocalAppearance.current.compact
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val base = MaterialTheme.colorScheme.surface
    val overlay = if (LocalDark.current) Color.White.copy(alpha = .14f) else Color.Black.copy(alpha = .08f)
    val background by animateColorAsState(
        if (pressed || selected) overlay.compositeOver(base) else base, tween(100), label = "notification highlight"
    )
    Surface(modifier.fillMaxWidth().padding(bottom = 2.dp), shape = RoundedCornerShape(12.dp), color = background) {
        Row(Modifier.fillMaxWidth().combinedClickable(
            interactionSource = interaction, indication = LocalIndication.current,
            onClick = { open(false) }, onLongClick = if (r.isCall) null else ({ open(true) })
        ).padding(horizontal = 10.dp, vertical = if (compact) 8.dp else 12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            if (!r.isCall) AppIcon(r.pkg, context, if (compact) 32 else 38)
            else Icon(Icons.Outlined.Call, appString(R.string.call))
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(listOf(r.appLabel, r.title).filter { it.isNotBlank() }.distinct().joinToString(" · "),
                    style = MaterialTheme.typography.titleSmall, maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                if (r.text.isNotBlank()) Text(r.text, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = if (compact) 1 else 2,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
            Spacer(Modifier.width(6.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text(timeFmt.format(Date(r.postedAt)), style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (count > 1) Text("×$count ", style = MaterialTheme.typography.labelSmall)
                    val displayedAction = r.userLabel ?: r.verdict
                    Icon(verdictIcon(displayedAction), actionName(displayedAction), Modifier.size(16.dp), tint = actionColor(displayedAction))
                    if (pending && r.userLabel == null) {
                        Icon(Icons.Filled.Circle, appString(R.string.needs_a_label), Modifier.padding(start = 4.dp).size(9.dp),
                            tint = if (LocalDark.current) Color(0xFFFFD54F) else Color(0xFFE4A000))
                    }
                    androidx.compose.animation.AnimatedVisibility(visible = r.userLabel != null,
                        enter = scaleIn(tween(160)) + fadeIn(), exit = fadeOut()) {
                        val tag = r.userLabel ?: r.verdict
                        Icon(Icons.Outlined.Check, appString(R.string.current_label, actionName(tag)), Modifier.size(16.dp), tint = actionColor(tag))
                    }
                }
            }
        }
    }
}

private fun verdictIcon(action: String) = when (action) {
    Action.BLOCK -> Icons.Outlined.Block
    Action.SILENCE -> Icons.Outlined.NotificationsOff
    else -> Icons.Outlined.NotificationsActive
}
