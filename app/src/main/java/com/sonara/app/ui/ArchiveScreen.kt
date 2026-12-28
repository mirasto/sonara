package com.sonara.app.ui

import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sonara.app.AppLanguage.string as appString
import com.sonara.app.R
import com.sonara.app.logic.withCount
import com.sonara.app.logic.totalsByVerdict
import com.sonara.app.data.VerdictCount
import com.sonara.app.AppLanguage
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.automirrored.outlined.Rule
import androidx.compose.material.icons.outlined.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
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
import com.sonara.app.logic.groupByApp
import com.sonara.app.logic.groupRepeats
import com.sonara.app.logic.learningFlow
import com.sonara.app.logic.matchesSearch
import com.sonara.app.logic.searchOlder
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.foundation.layout.*
import androidx.compose.ui.platform.testTag
import androidx.room.withTransaction
import androidx.compose.material3.Surface
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.sonara.app.data.Action
import com.sonara.app.logic.AlertOutcome
import com.sonara.app.data.Db
import com.sonara.app.data.NotifRecord
import com.sonara.app.data.SenderRule
import com.sonara.app.logic.ContentMode
import com.sonara.app.logic.RuleMatcher
import com.sonara.app.logic.ruleOrder
import com.sonara.app.ml.Ml
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val timeFmt = SimpleDateFormat("HH:mm", Locale.ROOT)

/** How another screen wants the notification list to open. */
data class ArchiveRequest(val needsLabel: Boolean = false, val search: Boolean = false, val open: Long? = null)

internal fun reviewFlow(db: Db, background: Boolean) = learningFlow(db, background).map { it.groups }

/** Calls are displayed and searched with localized text instead of their stored values. */
internal fun NotifRecord.displayed(): NotifRecord = if (!isCall) this else copy(
    appLabel = appString(R.string.call),
    title = if (title in listOf("Прихований номер", "Hidden number", "")) appString(R.string.hidden_number) else title,
    text = appString(if (verdict == Action.BLOCK) R.string.blocked else R.string.allowed)
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalCoroutinesApi::class)
@Composable
fun ArchiveScreen(modifier: Modifier = Modifier, review: Boolean = false, request: ArchiveRequest = ArchiveRequest(),
                  onClose: () -> Unit = {}, onPermissions: () -> Unit = {}) {
    val context = LocalContext.current
    val db = remember { Db.get(context) }
    val haptics = LocalHapticFeedback.current
    var verdict by rememberSaveable { mutableStateOf<String?>(null) }
    var source by rememberSaveable { mutableStateOf("all") }
    var days by rememberSaveable { mutableStateOf(0) }
    var query by rememberSaveable { mutableStateOf("") }
    var onlyCalls by rememberSaveable { mutableStateOf(false) }
    var needsLabel by rememberSaveable { mutableStateOf(request.needsLabel) }
    var onlyLabeled by rememberSaveable { mutableStateOf(false) }
    var selected by remember { mutableStateOf<List<NotifRecord>?>(null) }

    val calls = LocalAppearance.current.calls
    val hideBackground = LocalAppearance.current.hideBackground
    // The label filter lists everything the user has labeled.
    val background = !hideBackground || onlyLabeled
    var quick by remember { mutableStateOf(false) }
    val since = if (days == 0) Long.MIN_VALUE else java.time.LocalDate.now().minusDays(days - 1L)
        .atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
    val pending by remember(db, hideBackground) { reviewFlow(db, !hideBackground) }.collectAsStateWithLifecycle(initialValue = null)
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
        val flow = remember(db, verdict, since, onlyLabeled, calls, onlyCalls, background, search) {
            db.notifDao().filtered(verdict, null, since, onlyLabeled, calls, onlyCalls, background)
                .transformLatest { rows ->
                    emit(groupRepeats(rows))
                    if (search.isEmpty() || rows.size < ARCHIVE_LIMIT) return@transformLatest
                    // Show recent matches at once, then search the rest when typing pauses.
                    delay(250)
                    val older = searchOlder(rows.last(), { it.displayed().matchesSearch(search) }) { before ->
                        db.notifDao().olderPage(verdict, since, onlyLabeled, calls, onlyCalls,
                            before.postedAt, before.id, SEARCH_PAGE, background)
                    }
                    if (older.isNotEmpty()) emit(groupRepeats(rows + older))
                }.flowOn(Dispatchers.Default)
        }
        // Keep the previous rows until Room emits for the new filter. Null means no result yet.
        flow.collectAsStateWithLifecycle(initialValue = null).value
    }
    val apps = if (source == "all") emptyList() else rememberApplications()
    val packages = remember(apps, source) {
        apps.filter { it.system == (source == "system") }.mapTo(hashSetOf()) { it.pkg }
    }
    // A text search runs outside SQLite, so exact totals are not known then.
    val counts = if (review || query.isNotBlank()) null else {
        val rows = if (needsLabel) remember(pending, since) {
            pending?.flatten()?.filter { it.postedAt >= since }?.map { VerdictCount(it.pkg, it.isCall, it.verdict, 1) }
        } else {
            val flow = remember(db, since, onlyLabeled, calls, onlyCalls, background) {
                db.notifDao().verdictCounts(since, onlyLabeled, calls, onlyCalls, background)
            }
            flow.collectAsStateWithLifecycle(initialValue = null).value
        }
        remember(rows, source, packages) {
            rows?.let { totalsByVerdict(it, if (source == "all") null else packages) }
        }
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
    var toOpen by rememberSaveable { mutableStateOf(request.open) }
    LaunchedEffect(members) {
        val id = toOpen
        if (id != null && groups != null) {
            selected = members.values.firstOrNull { group -> group.any { it.id == id } }
            toOpen = null
        }
    }
    val byDay = remember(filtered) {
        val zone = java.time.ZoneId.systemDefault()
        filtered.groupBy { java.time.Instant.ofEpochMilli(it.postedAt).atZone(zone).toLocalDate() }
    }
    // Search results and the rows to label must all be visible at once.
    val groupApps = LocalAppearance.current.groupApps && !review && !needsLabel && query.isBlank()
    var expanded by rememberSaveable { mutableStateOf(listOf<String>()) }
    val rowsByDay = remember(byDay, groupApps, expanded) {
        byDay.mapValues { (date, events) ->
            if (!groupApps) events.map { ListedRow(it) }
            else groupByApp(events).flatMap { rows ->
                val key = "$date|${rows.first().pkg}"
                if (rows.size == 1) listOf(ListedRow(rows.first()))
                else listOf(ListedRow(rows.first(), key, rows)) +
                    if (key in expanded) rows.map { ListedRow(it, nested = true) } else emptyList()
            }
        }
    }
    val day = remember {
        java.time.format.DateTimeFormatter.ofPattern("d MMMM yyyy", AppLanguage.locale)
    }
    fun dayName(date: java.time.LocalDate): String {
        val today = java.time.LocalDate.now()
        return when (date) {
            today -> appString(R.string.today)
            today.minusDays(1) -> appString(R.string.yesterday)
            else -> day.format(date)
        }
    }

    val list = rememberLazyListState()
    var searching by rememberSaveable { mutableStateOf(request.search) }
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
    // Start from the top after a filter change, but keep the position when the tab opens again.
    val filterKey = listOf(query, source, days, needsLabel, onlyCalls, onlyLabeled, hideBackground, verdict).joinToString("|")
    var shownFilter by rememberSaveable { mutableStateOf(filterKey) }
    LaunchedEffect(filterKey) {
        if (shownFilter != filterKey) list.scrollToItem(0)
        shownFilter = filterKey
    }
    Box(modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().padding(horizontal = 14.dp)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
                if (review) IconButton(onClick = onClose) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, appString(R.string.close))
                }
                Text(if (review) appString(R.string.predictions) else appString(R.string.notifications), Modifier.weight(1f).padding(start = 4.dp),
                    style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                IconButton(onClick = { searching = !searching; query = "" }) {
                    Icon(if (searching) Icons.Outlined.Close else Icons.Outlined.Search, appString(R.string.search))
                }
                if (!review) {
                    if (filters > 0 || verdict != null || query.isNotBlank()) {
                        IconButton(onClick = { reset() }) { Icon(Icons.Outlined.RestartAlt, appString(R.string.reset_filters)) }
                    }
                    IconButton(onClick = { menu = true }) {
                        Icon(Icons.Outlined.Tune, appString(R.string.filters))
                    }
                }
            }
            if (searching) SearchBox(query, appString(R.string.search_notifications)) { query = it }
            if (!review) {
                val options = listOf("" to R.string.label_all, Action.ALLOW to R.string.sound,
                    Action.SILENCE to R.string.action_quiet, Action.BLOCK to R.string.filter_block)
                    .map { (key, label) -> key to withCount(appString(label), counts?.let { it[key] ?: 0 }) }
                ChoiceRow(options, verdict.orEmpty(), "verdict") { verdict = it.ifBlank { null } }
                Spacer(Modifier.height(6.dp))
            }
            if (menu) {
                Sheet(appString(R.string.filters), onDismiss = { menu = false }, footer = {
                    ButtonRow {
                        PlainButton(appString(R.string.reset), Modifier.weight(1f)) { reset() }
                        MainButton(appString(R.string.show_count, filtered.size), Modifier.weight(1f)) { menu = false }
                    }
                }) {
                    SubTitle(appString(R.string.period))
                    ChoiceRow(listOf("0" to appString(R.string.all_time), "1" to appString(R.string.today),
                        "7" to appString(R.string.days), "30" to appString(R.string.days_alt)), days.toString(), "days") {
                        days = it.toInt()
                    }
                    SubTitle(appString(R.string.apps))
                    ChoiceRow(listOf("all" to appString(R.string.label_all), "installed" to appString(R.string.installed), "system" to appString(R.string.system_apps)),
                        source, "source") {
                        source = it
                        if (it != "all") onlyCalls = false
                    }
                    RowGroup {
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
                    }
                }
            }
            if (review || needsLabel) Box(Modifier.padding(start = 4.dp, top = 4.dp, bottom = 4.dp)) {
                Hint(appString(R.string.one_label_applies_to_all_similar))
            }
            // An empty list would lose the saved position while rows load.
            if (groups != null) LazyColumn(Modifier.fillMaxSize(), state = list) {
                if (filtered.isEmpty()) item {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 56.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Surface(shape = RoundedCornerShape(22.dp), color = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer) {
                            Icon(Icons.Outlined.Notifications, null, Modifier.padding(20.dp).size(32.dp))
                        }
                        val narrowed = query.isNotBlank() || verdict != null || source != "all" || days != 0
                        Text(when {
                            narrowed -> appString(R.string.no_results)
                            needsLabel -> appString(R.string.no_notifications_to_label)
                            review -> appString(R.string.all_caught_up)
                            onlyLabeled -> appString(R.string.no_labels_yet)
                            onlyCalls -> appString(R.string.no_calls_yet)
                            else -> appString(R.string.no_notifications)
                        }, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                        Text(when {
                            narrowed -> appString(R.string.change_your_search_or_filter)
                            onlyLabeled -> appString(R.string.open_a_notification_and_choose_a)
                            review || needsLabel -> appString(R.string.notifications_sonara_is_unsure_about_will)
                            onlyCalls -> appString(R.string.calls_android_sends_to_sonara_will)
                            else -> appString(R.string.new_notifications_will_appear_here_check)
                        }, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (!review && !rememberDndState(rememberResumeCount()).listener) {
                            SoftButton(appString(R.string.permissions), Modifier.fillMaxWidth(), onClick = onPermissions)
                        }
                    }
                }
                // Rows fade in but do not slide: sliding rows would pass over the dates between them.
                fun androidx.compose.foundation.lazy.LazyItemScope.rowMotion() =
                    Modifier.animateItem(placementSpec = null, fadeOutSpec = null)
                rowsByDay.forEach { (date, events) ->
                    item(key = date.toString()) {
                        Text(dayName(date), Modifier.fillMaxWidth().padding(start = 4.dp, top = 12.dp, bottom = 6.dp).semantics { heading() },
                            style = MaterialTheme.typography.titleSmall)
                    }
                    itemsIndexed(events, key = { _, it -> it.group ?: it.row.id }) { i, item ->
                        val r = item.row
                        if (item.group != null) {
                            val open = item.group in expanded
                            AppGroupCard(r, item.rows.sumOf { members.getValue(it.id).size },
                                item.rows.any { row -> members.getValue(row.id).any { it.id in pendingIds } },
                                open, rowMotion(), first = i == 0, last = i == events.lastIndex) {
                                expanded = if (open) expanded - item.group else expanded + item.group
                            }
                            return@itemsIndexed
                        }
                        val group = members.getValue(r.id)
                        NotificationCard(r, group.size, group.any { it.id in pendingIds },
                            selected?.firstOrNull()?.id == r.id, rowMotion(),
                            first = i == 0, last = i == events.lastIndex, nested = item.nested, open = { longPress ->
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
        var editingRule by remember(r.id) { mutableStateOf<SenderRule?>(null) }
        val senderRules by remember(db) { db.ruleDao().senderRules() }.collectAsStateWithLifecycle(initialValue = null)
        // A rule with this exact title that already covers the notification is edited instead of duplicated.
        val senderRule = remember(senderRules, r) {
            senderRules?.sortedWith(ruleOrder)?.firstOrNull {
                val ruleTitle = if (it.contentMode == null) it.pattern else it.titleFilter.orEmpty()
                ruleTitle.equals(r.title.trim(), true) && RuleMatcher(it).matches(r.pkg, r.title, r.text)
            }
        }
        val busy = remember(r.id) { mutableStateOf(false) }
        val appRules by remember(db) { db.ruleDao().appRules() }.collectAsStateWithLifecycle(initialValue = null)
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

        val posted = java.time.Instant.ofEpochMilli(r.postedAt).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
        Sheet(r.appLabel, onDismiss = ::dismiss, detail = "${dayName(posted)}, ${timeFmt.format(Date(r.postedAt))}",
            closeTag = "close-notification",
            leading = if (r.isCall) null else ({ AppIcon(r.pkg, context, 40) }),
            overlay = { SnackbarHost(messages, Modifier.align(Alignment.BottomCenter)) }) {
            val done = if (r.isCall) null else verdictDescription(r.verdict, r.outcome)
            Row {
                if (done == null) ActionChip(r.verdict)
                else Surface(color = actionColor(r.verdict).copy(alpha = 0.15f), contentColor = actionColor(r.verdict),
                    shape = CircleShape) {
                    Text(done, Modifier.padding(horizontal = 8.dp, vertical = 3.dp), style = MaterialTheme.typography.labelSmall)
                }
            }
            if (!quick && (r.title.isNotBlank() || r.text.isNotBlank())) {
                Column(Modifier.fillMaxWidth().heightIn(max = 112.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    if (r.title.isNotBlank()) Text(r.title, style = MaterialTheme.typography.titleMedium)
                    if (r.text.isNotBlank()) Text(r.text, style = MaterialTheme.typography.bodyMedium)
                }
            }
            if (!r.isCall) {
                if (!quick) SubTitle(appString(R.string.teach_sonara))
                if (appAction != Action.ML && appAction != Action.DEFAULT)
                    Hint(appString(R.string.active_app_rule) + actionName(appAction))
                if (group.size > 1) Hint(appString(R.string.apply_to_entire_group, group.size))
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (a in listOf(Action.ALLOW, Action.SILENCE, Action.BLOCK)) {
                        ActionTile(a, r.userLabel == a, Modifier.weight(1f).testTag("label-$a"), enabled = !busy.value) {
                            label(a)
                        }
                    }
                }
                if (r.userLabel != null) Hint(appString(R.string.tap_again_to_remove_label))
                if (!quick) {
                    SoftButton(appString(if (senderRule == null) R.string.create_rule else R.string.edit_rule),
                        Modifier.fillMaxWidth().testTag("notification-rule"), Icons.AutoMirrored.Outlined.Rule,
                        enabled = !busy.value && senderRules != null) {
                        val text = r.text.trim()
                        editingRule = senderRule ?: SenderRule(pkg = r.pkg, pattern = text.ifEmpty { r.title.trim() },
                            inText = false, contentMode = if (text.isEmpty()) null else ContentMode.PHRASE.name,
                            titleFilter = if (text.isEmpty()) null else r.title.trim().ifEmpty { null },
                            action = r.userLabel ?: r.verdict.takeIf { done != null } ?: Action.SILENCE)
                    }
                    Hint(appString(R.string.rule_from_notification_hint))
                }
            }
            // In quick mode the tiles are the last item, so keep them clear of the snackbar.
            if (quick && messages.currentSnackbarData != null) Spacer(Modifier.height(68.dp))
        }
        editingRule?.let { rule ->
            val name = if (rule.pkg == r.pkg) r.appLabel else null
            RuleEditor(rule, appName = name) { editingRule = null }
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

/** One line of the list: a notification, or the header of an app group when [group] is set. */
private class ListedRow(val row: NotifRecord, val group: String? = null, val rows: List<NotifRecord> = emptyList(),
                        val nested: Boolean = false)

/** Header of several notifications from one app. It shows the newest one while the group is closed. */
@Composable
private fun AppGroupCard(r: NotifRecord, count: Int, pending: Boolean, expanded: Boolean, modifier: Modifier,
                         first: Boolean, last: Boolean, onClick: () -> Unit) {
    val compact = LocalAppearance.current.compact
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val ellipsis = androidx.compose.ui.text.style.TextOverflow.Ellipsis
    val state = appString(if (expanded) R.string.expanded else R.string.collapsed)
    val turn by androidx.compose.animation.core.animateFloatAsState(if (expanded) 180f else 0f, label = "group")
    val top = if (first) 18.dp else 0.dp
    val bottom = if (last) 18.dp else 0.dp
    Surface(onClick, modifier.fillMaxWidth().testTag("group-${r.pkg}").semantics { stateDescription = state },
        shape = RoundedCornerShape(top, top, bottom, bottom), color = MaterialTheme.colorScheme.surface) {
        if (!first) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Row(Modifier.fillMaxWidth().heightIn(min = if (compact) 44.dp else 60.dp)
            .padding(horizontal = 12.dp, vertical = if (compact) 6.dp else 10.dp),
            verticalAlignment = Alignment.CenterVertically) {
            AppIcon(r.pkg, LocalContext.current, if (compact) 26 else 36)
            Spacer(Modifier.width(10.dp))
            val name = "${r.appLabel} · $count"
            val preview = if (expanded) "" else listOf(r.title, r.text).filter { it.isNotBlank() }.joinToString(": ")
            if (compact) Row(Modifier.weight(1f)) {
                Text(name, Modifier.widthIn(max = 170.dp), maxLines = 1, fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.bodyMedium, overflow = ellipsis)
                Text(preview, Modifier.weight(1f).padding(start = 8.dp), color = muted, maxLines = 1,
                    style = MaterialTheme.typography.bodyMedium, overflow = ellipsis)
            }
            else Column(Modifier.weight(1f)) {
                Text(name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = ellipsis)
                if (preview.isNotEmpty()) Text(preview, style = MaterialTheme.typography.bodySmall, color = muted,
                    maxLines = 2, overflow = ellipsis)
            }
            Spacer(Modifier.width(6.dp))
            // Once the group is open, its rows show their own question marks.
            if (pending && !expanded) Icon(Icons.AutoMirrored.Outlined.HelpOutline, appString(R.string.needs_a_label),
                Modifier.size(18.dp), tint = if (LocalDark.current) Color(0xFFFFD54F) else Color(0xFFC27C00))
            Icon(Icons.Outlined.ExpandMore, null, Modifier.size(18.dp).rotate(turn), tint = muted)
            Text(timeFmt.format(Date(r.postedAt)), Modifier.padding(start = 6.dp).widthIn(min = 34.dp),
                style = MaterialTheme.typography.labelSmall, color = muted, textAlign = TextAlign.End)
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun NotificationCard(r: NotifRecord, count: Int, pending: Boolean, selected: Boolean, modifier: Modifier,
                              first: Boolean, last: Boolean, nested: Boolean = false, open: (Boolean) -> Unit) {
    val context = LocalContext.current
    val compact = LocalAppearance.current.compact
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val base = MaterialTheme.colorScheme.surface
    val overlay = if (LocalDark.current) Color.White.copy(alpha = .14f) else Color.Black.copy(alpha = .08f)
    val background by animateColorAsState(
        if (pressed || selected) overlay.compositeOver(base) else base, tween(100), label = "notification highlight"
    )
    // Rows of one day form a single card.
    val top = if (first) 18.dp else 0.dp
    val bottom = if (last) 18.dp else 0.dp
    Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(top, top, bottom, bottom), color = background) {
        if (!first) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Row(Modifier.fillMaxWidth().combinedClickable(
            interactionSource = interaction, indication = LocalIndication.current,
            onClick = { open(false) }, onLongClick = if (r.isCall) null else ({ open(true) })
        ).heightIn(min = if (compact) 44.dp else 60.dp).padding(horizontal = 12.dp, vertical = if (compact) 6.dp else 10.dp),
            verticalAlignment = Alignment.CenterVertically) {
            val icon = if (compact) 26 else 36
            // The compact row has no room for the app name, so screen readers get it from the icon.
            Box(Modifier.semantics { contentDescription = r.appLabel }) {
                // The header of the group already shows the icon.
                if (nested) Spacer(Modifier.size(icon.dp))
                else if (!r.isCall) AppIcon(r.pkg, context, icon)
                else Icon(Icons.Outlined.Call, null, Modifier.size(icon.dp))
            }
            Spacer(Modifier.width(10.dp))
            val muted = MaterialTheme.colorScheme.onSurfaceVariant
            if (compact) Row(Modifier.weight(1f)) {
                Text(r.title.ifBlank { r.appLabel }, Modifier.widthIn(max = 170.dp), maxLines = 1, fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.bodyMedium, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                Text(r.text, Modifier.weight(1f).padding(start = 8.dp), color = muted, maxLines = 1,
                    style = MaterialTheme.typography.bodyMedium, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
            else Column(Modifier.weight(1f)) {
                Text(listOf(r.appLabel, r.title).filter { it.isNotBlank() }.distinct().joinToString(" · "),
                    style = MaterialTheme.typography.titleSmall, maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                if (r.text.isNotBlank()) Text(r.text, style = MaterialTheme.typography.bodySmall, color = muted, maxLines = 2,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
            Spacer(Modifier.width(6.dp))
            if (count > 1) Text("×$count ", style = MaterialTheme.typography.labelSmall, color = muted)
            val displayedAction = r.userLabel ?: r.verdict
            // The check means only that the user has answered. It stands before the icon to keep icons in one column.
            androidx.compose.animation.AnimatedVisibility(visible = r.userLabel != null,
                enter = scaleIn(tween(160)) + fadeIn(), exit = fadeOut()) {
                Icon(Icons.Outlined.Check, null, Modifier.padding(end = 3.dp).size(15.dp), tint = muted)
            }
            // One icon per row: a question for the user, or the final choice. The window shows the details.
            if (pending && r.userLabel == null)
                Icon(Icons.AutoMirrored.Outlined.HelpOutline, appString(R.string.needs_a_label), Modifier.size(18.dp),
                    tint = if (LocalDark.current) Color(0xFFFFD54F) else Color(0xFFC27C00))
            else {
                // Without a label the icon shows what happened, so a silent alert never looks like a sound.
                val silent = r.userLabel == null && r.verdict == Action.ALLOW && r.outcome !in audibleOutcomes
                Icon(if (silent) outcomeIcon(r.outcome) else actionIcon(displayedAction),
                    if (r.userLabel != null) appString(R.string.current_label, actionName(displayedAction))
                    else if (silent) verdictDescription(r.verdict, r.outcome) else actionName(displayedAction),
                    Modifier.size(18.dp), tint = if (silent) muted else actionColor(displayedAction))
            }
            Text(timeFmt.format(Date(r.postedAt)), Modifier.padding(start = 6.dp).widthIn(min = 34.dp),
                style = MaterialTheme.typography.labelSmall, color = muted, textAlign = TextAlign.End)
        }
    }
}

/** What Sonara did with a notification, or null for a value it cannot describe. */
private fun verdictDescription(verdict: String, outcome: String?): String? = when (verdict) {
    Action.ALLOW -> appString(when (outcome) {
        AlertOutcome.SOUND -> R.string.outcome_sound
        AlertOutcome.VIBRATION -> R.string.outcome_vibration
        AlertOutcome.NIGHT_VIBRATION -> R.string.outcome_night_vibration
        AlertOutcome.NIGHT -> R.string.outcome_night
        AlertOutcome.SILENT_MODE -> R.string.outcome_silent_mode
        AlertOutcome.QUIET -> R.string.outcome_quiet
        AlertOutcome.APP_MUTED -> R.string.outcome_app_muted
        AlertOutcome.REPEAT -> R.string.outcome_repeat
        AlertOutcome.CALL -> R.string.outcome_call
        AlertOutcome.VOLUME -> R.string.outcome_volume
        AlertOutcome.FAILED -> R.string.outcome_failed
        AlertOutcome.PHONE_DND -> R.string.outcome_phone_dnd
        AlertOutcome.PHONE -> R.string.outcome_phone
        AlertOutcome.CHANNEL -> R.string.outcome_channel
        AlertOutcome.CHANNEL_VIBRATION -> R.string.outcome_channel_vibration
        AlertOutcome.PHONE_VIBRATION -> R.string.outcome_phone_vibration
        AlertOutcome.PHONE_SILENT -> R.string.outcome_phone_silent
        else -> R.string.sonara_allowed
    })
    Action.SILENCE -> appString(R.string.sonara_showed_silently)
    Action.BLOCK -> appString(R.string.sonara_blocked)
    else -> null
}

/** Older rows have no outcome. The phone may have played a sound by itself. */
private val audibleOutcomes = setOf(null, AlertOutcome.SOUND, AlertOutcome.PHONE)

private fun outcomeIcon(outcome: String?) = when (outcome) {
    AlertOutcome.VIBRATION, AlertOutcome.NIGHT_VIBRATION, AlertOutcome.CHANNEL_VIBRATION,
    AlertOutcome.PHONE_VIBRATION -> Icons.Outlined.Vibration
    else -> Icons.Outlined.NotificationsPaused
}
