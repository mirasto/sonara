package com.sonara.app.ui

import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.sonara.app.data.NotifRecord
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.DoNotDisturbOn
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Vibration
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.sonara.app.AppLanguage.string as appString
import com.sonara.app.R
import com.sonara.app.data.Action
import com.sonara.app.data.Db
import com.sonara.app.data.Prefs
import com.sonara.app.logic.FilterStatus
import com.sonara.app.logic.Modes
import com.sonara.app.logic.groupRepeats
import com.sonara.app.service.Dnd
import com.sonara.app.service.NotifierListener
import com.sonara.app.service.Sounder
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

private const val RECENT_ROWS = 60
private const val RECENT_GROUPS = 5

/**
 * Filtering state and quick controls on one screen. Today's counts, the labeling card and recent
 * notifications are optional blocks, hidden by default.
 */
@Composable
internal fun HomeScreen(modifier: Modifier, onNotifications: (ArchiveRequest) -> Unit, onPermissions: () -> Unit,
                        onGuide: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { Prefs.get(context) }
    val db = remember { Db.get(context) }
    // Modes can change from the notification shade or the schedule while this screen is open.
    val changes = rememberPrefsChanges()
    val refresh = rememberResumeCount()
    LaunchedEffect(refresh) { Dnd.apply(context) }
    val dnd = rememberDndState(refresh)
    val state = remember(changes, refresh) { HomeState(prefs) }
    LifecycleResumeEffect(Unit) {
        if (!NotifierListener.connected &&
            context.packageName in NotificationManagerCompat.getEnabledListenerPackages(context)
        ) NotifierListener.reconnect(context)
        onPauseOrDispose { }
    }
    val appearance = LocalAppearance.current

    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { PageTitle("Sonara") }
            IconButton(onClick = { onNotifications(ArchiveRequest(search = true)) }) {
                Icon(Icons.Outlined.Search, appString(R.string.search_notifications))
            }
        }
        FilterCard(state, dnd)
        if (!dnd.listener || !dnd.ready) Setup(dnd, onPermissions, onGuide)
        Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val silencing by NotifierListener.silencing.collectAsStateWithLifecycle()
            val missing = state.quiet && !silencing && !(dnd.access && dnd.listener)
            QuickTile(Icons.Outlined.DoNotDisturbOn, appString(R.string.do_not_disturb),
                appString(when {
                    missing -> R.string.quiet_mode_missing_access
                    state.quiet -> R.string.on
                    else -> R.string.off
                }), state.quiet, "quiet-mode-switch", Modifier.weight(1f)) {
                prefs.quietMode = it
                Dnd.apply(context, start = it)
                NotifierListener.instance?.updateStatusNote()
                NotifierListener.requestSweep()
            }
            QuickTile(Icons.Outlined.DarkMode, appString(R.string.night_mode), state.nightHours,
                state.nightEnabled, "night-mode-switch", Modifier.weight(1f)) {
                prefs.nightEnabled = it
                Modes.clearOverride(prefs)
                Sounder.showStatus(context)
            }
        }
        if (state.quiet && state.nightEnabled) Text(appString(R.string.both_modes_hint, state.nightHours),
            Modifier.padding(horizontal = 4.dp).testTag("both-modes-hint"),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        ModePicker("home-mode")
        if (appearance.homeToday) TodayCard(db)
        // Both optional blocks share one learning flow.
        val review = if (appearance.homeLabels || appearance.homeRecent)
            remember(db, appearance.hideBackground) { reviewFlow(db, !appearance.hideBackground) }.collectAsStateWithLifecycle(initialValue = emptyList()).value
        else emptyList()
        if (appearance.homeLabels) LabelCard(review.size) { onNotifications(ArchiveRequest(needsLabel = true)) }
        if (appearance.homeRecent) Recent(db, review) { onNotifications(ArchiveRequest(open = it)) }
        Spacer(Modifier.height(12.dp))
    }
}

/** Missing permissions and links to the guide. */
@Composable
private fun Setup(dnd: DndState, onPermissions: () -> Unit, onGuide: () -> Unit) {
    SubTitle(appString(R.string.required_permissions))
    RowGroup {
        if (!dnd.listener) PermissionRow(appString(R.string.notification_access), false,
            appString(R.string.read_and_filter_notifications), Icons.Outlined.Notifications, onPermissions)
        if (!dnd.ready) PermissionRow(appString(R.string.do_not_disturb_access), false,
            appString(R.string.replace_notification_sounds), Icons.Outlined.NotificationsOff, onPermissions)
    }
    if (!dnd.listener) Hint(appString(R.string.no_access_no_filtering))
    SubTitle(appString(R.string.first_steps))
    RowGroup {
        for (question in listOf(R.string.how_do_i_turn_on_filtering, R.string.what_do_the_three_actions_mean)) {
            ListRow(appString(question), icon = Icons.AutoMirrored.Outlined.HelpOutline, onClick = onGuide) { Chevron() }
        }
    }
}

private class HomeState(prefs: Prefs) {
    val enabled = prefs.enabled
    val quiet = prefs.quietMode
    val nightEnabled = prefs.nightEnabled
    val nightHours = nightHours(prefs)
    val night = Modes.isNightNow(prefs) && !Modes.overrideActive(prefs)
    val nightEnd = Modes.formatTime(prefs.nightEnd)
    val mode = Modes.label(Modes.notificationMode(prefs))
}

/** Increments whenever stored settings change or a minute passes, so schedules stay current. */
@Composable
private fun rememberPrefsChanges(): Int {
    val context = LocalContext.current
    var count by remember { mutableIntStateOf(0) }
    DisposableEffect(context) {
        val store = context.getSharedPreferences("sonara", 0)
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> count++ }
        store.registerOnSharedPreferenceChangeListener(listener)
        val clock = object : android.content.BroadcastReceiver() {
            override fun onReceive(ctx: android.content.Context, intent: android.content.Intent) { count++ }
        }
        val ticks = android.content.IntentFilter(android.content.Intent.ACTION_TIME_TICK).apply {
            addAction(android.content.Intent.ACTION_TIME_CHANGED)
            addAction(android.content.Intent.ACTION_TIMEZONE_CHANGED)
        }
        androidx.core.content.ContextCompat.registerReceiver(context, clock, ticks,
            androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED)
        onDispose {
            store.unregisterOnSharedPreferenceChangeListener(listener)
            context.unregisterReceiver(clock)
        }
    }
    return count
}

internal fun nightHours(prefs: Prefs) =
    "${Modes.formatTime(prefs.nightStart)}–${Modes.formatTime(prefs.nightEnd)}"

@Composable
private fun FilterCard(state: HomeState, dnd: DndState) {
    val context = LocalContext.current
    val prefs = remember { Prefs.get(context) }
    val connected by NotifierListener.connection.collectAsStateWithLifecycle()
    val enabled = state.enabled
    val status = FilterStatus.resolve(
        enabled = enabled, connected = connected, quietMode = state.quiet,
        controlsSound = dnd.active, systemDndActive = dnd.systemActive,
        night = state.night,
    )
    val problem = status == FilterStatus.DISCONNECTED || status == FilterStatus.PAUSED || status == FilterStatus.OTHER_DND
    val working = enabled && !problem
    val colors = MaterialTheme.colorScheme
    val hero = if (LocalDark.current) Color(0xFF16307F) else Color(0xFF0A1E5C)
    val container by animateColorAsState(if (working) hero else colors.surfaceVariant, label = "filter card")
    val content = if (working) Color.White else colors.onSurface
    Surface(shape = MaterialTheme.shapes.large, color = container, contentColor = content) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            if (problem) Icon(Icons.Outlined.WarningAmber, null, Modifier.size(34.dp), tint = colors.error)
            else SoundWave(content, Modifier.width(44.dp).height(32.dp))
            Column(Modifier.weight(1f)) {
                Text(appString(R.string.notification_filtering), style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold)
                Text(when (status) {
                    FilterStatus.OFF -> appString(R.string.off)
                    FilterStatus.DISCONNECTED -> appString(R.string.notification_service_disconnected)
                    FilterStatus.DO_NOT_DISTURB -> appString(R.string.do_not_disturb)
                    FilterStatus.OTHER_DND -> appString(R.string.another_quiet_mode_is_already_active)
                    FilterStatus.PAUSED -> appString(R.string.sound_replacement_paused)
                    FilterStatus.NIGHT -> appString(R.string.night_mode_until,
                        state.nightEnd, state.mode)
                    FilterStatus.ACTIVE -> appString(R.string.filtering_active)
                }, Modifier.padding(top = 2.dp).testTag("filter-status"), style = MaterialTheme.typography.bodyMedium)
                if (status == FilterStatus.DISCONNECTED && dnd.listener) {
                    FilledTonalButton(
                        onClick = { NotifierListener.reconnect(context) },
                        modifier = Modifier.padding(top = 8.dp).testTag("reconnect-listener"),
                    ) { Text(appString(R.string.reconnect)) }
                }
                if (status == FilterStatus.PAUSED && dnd.access) {
                    FilledTonalButton(
                        onClick = {
                            Dnd.apply(context, start = true)
                            NotifierListener.instance?.updateStatusNote()
                        },
                        modifier = Modifier.padding(top = 8.dp).testTag("resume-sound-replacement"),
                    ) { Text(appString(R.string.resume_sound_replacement)) }
                }
            }
            val title = appString(R.string.notification_filtering)
            Switch(
                checked = enabled,
                onCheckedChange = {
                    prefs.enabled = it
                    Dnd.apply(context, start = it)
                    NotifierListener.instance?.updateStatusNote()
                    NotifierListener.requestSweep()
                },
                modifier = Modifier.testTag("filter-switch").semantics { contentDescription = title },
                colors = if (working) SwitchDefaults.colors(checkedTrackColor = Color.White, checkedThumbColor = hero)
                    else SwitchDefaults.colors(),
            )
        }
    }
}

/** The five bars from the Sonara logo. */
@Composable
internal fun SoundWave(color: Color, modifier: Modifier) {
    Canvas(modifier) {
        val levels = listOf(.2f, .5f, 1f, .5f, .2f)
        val stroke = size.width / 9f
        levels.forEachIndexed { i, level ->
            val x = stroke / 2 + i * (size.width - stroke) / (levels.size - 1)
            val half = (size.height - stroke) * level / 2
            drawLine(color, Offset(x, center.y - half), Offset(x, center.y + half), stroke, StrokeCap.Round)
        }
    }
}

@Composable
private fun QuickTile(icon: ImageVector, title: String, detail: String, checked: Boolean, tag: String,
                      modifier: Modifier, onToggle: (Boolean) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val container by animateColorAsState(if (checked) colors.primary else colors.surface, label = "tile")
    Surface(shape = MaterialTheme.shapes.medium, color = container,
        contentColor = if (checked) colors.onPrimary else colors.onSurface, modifier = modifier.fillMaxHeight()) {
        Column(
            Modifier.testTag(tag).toggleable(checked, role = Role.Switch, onValueChange = onToggle).padding(14.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Icon(icon, null)
            Column(Modifier.padding(top = 10.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(detail, style = MaterialTheme.typography.bodySmall,
                    color = if (checked) colors.onPrimary else colors.onSurfaceVariant)
            }
        }
    }
}

/** The four alert modes. Used on the home screen and in sound settings. */
@Composable
internal fun ModePicker(tag: String) {
    val context = LocalContext.current
    val prefs = remember { Prefs.get(context) }
    val changes = rememberPrefsChanges()
    val refresh = rememberResumeCount()
    val mode = remember(changes, refresh) { Modes.notificationMode(prefs) }
    val options = listOf(Modes.NORMAL to Icons.AutoMirrored.Outlined.VolumeUp, Modes.VIBRATE to Icons.Outlined.Vibration,
        Modes.BOTH to Icons.Outlined.NotificationsActive, Modes.SILENT to Icons.Outlined.NotificationsOff)
    val colors = MaterialTheme.colorScheme
    Surface(shape = MaterialTheme.shapes.medium, color = colors.surfaceVariant) {
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).selectableGroup().padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            for ((key, icon) in options) {
                val selected = key == mode
                val background by animateColorAsState(if (selected) colors.surface else colors.surfaceVariant, label = "mode")
                val tint = if (selected) colors.primary else colors.onSurfaceVariant
                Column(
                    // The longest label gets more room.
                    Modifier.weight(if (key == Modes.BOTH) 1.35f else 1f).fillMaxHeight().heightIn(min = 60.dp)
                        .clip(RoundedCornerShape(15.dp)).background(background).testTag("$tag-$key")
                        .selectable(selected, role = Role.RadioButton) {
                            Modes.applyManual(prefs, key)
                            NotifierListener.instance?.updateStatusNote()
                        }.padding(horizontal = 4.dp, vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                ) {
                    Icon(icon, null, Modifier.size(22.dp), tint = tint)
                    Text(Modes.label(key), Modifier.padding(top = 3.dp), color = tint, textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
                }
            }
        }
    }
}

@Composable
private fun TodayCard(db: Db) {
    val today = rememberToday()
    val background = !LocalAppearance.current.hideBackground
    val traffic by remember(db, today, background) {
        val zone = ZoneId.systemDefault()
        db.notifDao().traffic(today.atStartOfDay(zone).toInstant().toEpochMilli(),
            today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli(), background)
    }.collectAsStateWithLifecycle(initialValue = emptyList())
    val counts = listOf(
        Triple(Action.ALLOW, appString(R.string.action_sound), traffic.sumOf { it.allowed }),
        Triple(Action.SILENCE, appString(R.string.action_quiet), traffic.sumOf { it.quiet }),
        Triple(Action.BLOCK, appString(R.string.blocked), traffic.sumOf { it.blocked }),
    )
    val total = counts.sumOf { it.third }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
        Column(Modifier.weight(1f)) { SubTitle(appString(R.string.today)) }
        Hint(appString(R.string.notification_count, total))
    }
    Surface(shape = MaterialTheme.shapes.medium) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row {
                counts.forEach { (action, label, count) ->
                    Column(Modifier.weight(1f)) {
                        Text(count.toString(), style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold, color = actionColor(action))
                        Hint(label)
                    }
                }
            }
            if (total > 0) Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                counts.filter { it.third > 0 }.forEach { (action, _, count) ->
                    Spacer(Modifier.weight(count.toFloat()).height(8.dp).background(actionColor(action), CircleShape))
                }
            }
        }
    }
}

/** Shown only when ML is unsure about at least one group. */
@Composable
private fun LabelCard(pending: Int, open: () -> Unit) {
    if (pending == 0) return
    val colors = MaterialTheme.colorScheme
    Surface(onClick = open, shape = MaterialTheme.shapes.medium, color = colors.primaryContainer,
        contentColor = colors.onPrimaryContainer, modifier = Modifier.testTag("home-needs-label")) {
        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Icons.Outlined.Psychology, null)
            Column(Modifier.weight(1f)) {
                Text("${appString(R.string.needs_a_label)} · $pending", style = MaterialTheme.typography.titleSmall)
                Text(appString(R.string.help_sonara_learn), style = MaterialTheme.typography.bodySmall)
            }
            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null)
        }
    }
}

@Composable
private fun Recent(db: Db, review: List<List<NotifRecord>>, open: (Long) -> Unit) {
    val calls = LocalAppearance.current.calls
    val background = !LocalAppearance.current.hideBackground
    val recent by remember(db, calls, background) {
        db.notifDao().recent(calls, RECENT_ROWS, background).map { groupRepeats(it).take(RECENT_GROUPS) }.flowOn(Dispatchers.Default)
    }.collectAsStateWithLifecycle(initialValue = null)
    val pendingIds = remember(review) { review.flatten().mapTo(hashSetOf()) { it.id } }
    val groups = recent ?: return
    SubTitle(appString(R.string.recent))
    if (groups.isEmpty()) SettingsGroup {
        Text(appString(R.string.no_notifications), style = MaterialTheme.typography.titleSmall)
        Hint(appString(R.string.new_notifications_will_appear_here_check))
    } else Column {
        groups.forEachIndexed { i, group ->
            key(group.first().id) {
                NotificationCard(group.first().displayed(), group.size, group.any { it.id in pendingIds }, selected = false, Modifier,
                    first = i == 0, last = i == groups.lastIndex) { open(group.first().id) }
            }
        }
    }
}
