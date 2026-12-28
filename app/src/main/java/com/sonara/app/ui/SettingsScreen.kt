package com.sonara.app.ui
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.semantics.contentDescription
import kotlinx.coroutines.CancellationException
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.outlined.*

import com.sonara.app.AppLanguage.string as appString
import com.sonara.app.R
import com.sonara.app.AppLanguage
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Surface
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import android.os.PowerManager
import android.provider.OpenableColumns
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text

import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.sonara.app.data.Db
import com.sonara.app.data.Prefs
import com.sonara.app.logic.FilterStatus
import com.sonara.app.logic.Modes
import com.sonara.app.service.Dnd
import com.sonara.app.service.NotifierListener
import com.sonara.app.service.SoundLevel
import com.sonara.app.service.Sounder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

// Settings categories and detail screens

private fun modeTitle(mode: String) = Modes.label(mode)

private enum class Section(private val titleId: Int, private val subtitleId: Int, val icon: ImageVector) {
    APPEARANCE(R.string.appearance, R.string.theme_and_rules_tab, Icons.Outlined.Tune),
    SOUND(R.string.sound, R.string.mode_tone_vibration_and_playback, Icons.Outlined.NotificationsActive),
    NIGHT(R.string.night_mode, R.string.scheduled_quiet_hours, Icons.Outlined.DarkMode),
    ML(R.string.machine_learning, R.string.labels_and_prediction_accuracy, Icons.Outlined.Psychology),
    STATS(R.string.statistics, R.string.notifications_by_time_and_app, Icons.Outlined.BarChart),
    DATA(R.string.data, R.string.history_and_backups, Icons.Outlined.Storage),
    DIAGNOSTICS(R.string.testing_and_diagnostics, R.string.testing_and_diagnostics_subtitle, Icons.Outlined.BugReport),
    PERMS(R.string.permissions, R.string.notifications_and_battery, Icons.Outlined.Security),
    GUIDE(R.string.how_sonara_works, R.string.guide_instructions_help, Icons.Outlined.HelpOutline);

    val title get() = appString(titleId)
    val subtitle get() = appString(subtitleId)
}

@Composable
fun SettingsScreen(modifier: Modifier = Modifier, permissions: Boolean = false, guide: Boolean = false, onCalls: () -> Unit = {}, onReset: () -> Unit = {}) {
    var sectionName by rememberSaveable { mutableStateOf(if (permissions) Section.PERMS.name else if (guide) Section.GUIDE.name else null) }
    val section = sectionName?.let { runCatching { Section.valueOf(it) }.getOrNull() }
    fun back() { sectionName = null }
    var reviewing by rememberSaveable { mutableStateOf(false) }
    BackHandler(enabled = section != null) {
        if (reviewing) reviewing = false else back()
    }

    val rootState = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    AnimatedContent(section, transitionSpec = {
        val direction = if (targetState == null) -1 else 1
        (slideInHorizontally(tween(200)) { direction * it / 4 } + fadeIn(tween(180))) togetherWith
            (slideOutHorizontally(tween(180)) { -direction * it / 4 } + fadeOut(tween(130)))
    }, label = "settings") { page ->
    if (reviewing && page == Section.ML) {
        ArchiveScreen(modifier, review = true, onClose = { reviewing = false })
    } else if (page == null) {
        rootState.SaveableStateProvider("root") {
            SettingsRoot(modifier, onCalls) { sectionName = it.name }
        }
    } else {
        Column(modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().padding(top = 8.dp, start = 4.dp, end = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { back() }) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = appString(R.string.back))
                }
                Text(page.title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold)
            }
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                when (page) {
                    Section.APPEARANCE -> AppearanceSection()
                    Section.SOUND -> SoundSection()
                    Section.NIGHT -> NightSection()
                    Section.ML -> MlSection { reviewing = true }
                    Section.STATS -> StatisticsSection()
                    Section.DATA -> DataSection(onReset)
                    Section.DIAGNOSTICS -> {
                        TestNotifications()
                        SubTitle(appString(R.string.diagnostics))
                        DiagnosticsSection()
                    }
                    Section.PERMS -> PermsSection()
                    Section.GUIDE -> SonaraGuide()
                }
                Spacer(Modifier.padding(bottom = 24.dp))
            }
        }
    }
    }
}

@Composable
private fun SettingsRoot(modifier: Modifier, onCalls: () -> Unit, onOpen: (Section) -> Unit) {
    val context = LocalContext.current
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        PageTitle(appString(R.string.settings))
        var search by rememberSaveable { mutableStateOf("") }
        SearchBox(search, appString(R.string.search_settings)) { search = it }
        val refresh = rememberResumeCount()
        LaunchedEffect(refresh) { Dnd.apply(context) }
        val dnd = rememberDndState(refresh)
        if (dnd.listener && dnd.ready) SettingsLink(Icons.Outlined.CheckCircle, appString(R.string.required_permissions_granted),
            actionColor(com.sonara.app.data.Action.ALLOW)) { onOpen(Section.PERMS) }
        else RequiredPermissions(dnd) { onOpen(Section.PERMS) }

        val query = search.trim()
        val groups = listOf(
            R.string.notifications to listOf(Section.SOUND, Section.NIGHT),
            R.string.learning to listOf(Section.ML, Section.STATS),
            R.string.system_settings to listOfNotNull(Section.APPEARANCE, Section.DATA,
                // Without a query the block above already leads to permissions.
                Section.PERMS.takeIf { query.isNotEmpty() }, Section.DIAGNOSTICS, Section.GUIDE),
        )
        // The language choice lives in the appearance section, so its names lead there.
        val language = listOf("Мова", "Language", "Українська", "English").any { it.contains(query, ignoreCase = true) }
        var found = false
        groups.forEach { (nameId, sections) ->
            val name = appString(nameId)
            // "Notifications" as a group name would match too much, so it is not searchable.
            val group = if (nameId == R.string.notifications) "" else name
            val matches = sections.filter {
                "$group ${it.title} ${it.subtitle}".contains(query, true) || language && it == Section.APPEARANCE
            }
            if (matches.isNotEmpty()) {
                found = true
                SubTitle(name)
                matches.forEach { s -> SettingsLink(s.icon, s.title) { onOpen(s) } }
            }
        }
        // Calls moved to the Control tab but stay reachable from settings search.
        if (query.isNotEmpty() && "${appString(R.string.calls)} ${appString(R.string.calls_subtitle)}".contains(query, true)) {
            found = true
            SettingsLink(Icons.Outlined.Call, appString(R.string.calls), onClick = onCalls)
        }
        if (!found) Hint(appString(R.string.no_results_try_sound_theme_or))
        Spacer(Modifier.padding(bottom = 12.dp))
    }
}

@Composable
private fun SettingsLink(icon: ImageVector, title: String, tint: Color = MaterialTheme.colorScheme.primary, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = MaterialTheme.shapes.medium) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer) {
                Icon(icon, null, Modifier.padding(10.dp), tint = tint)
            }
            Text(title, Modifier.weight(1f).padding(horizontal = 14.dp), style = MaterialTheme.typography.titleSmall)
            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun LanguageChoice() {
    val context = LocalContext.current
    ChoiceRow(listOf("system" to appString(R.string.system_theme), "uk" to "Українська", "en" to "English"),
        AppLanguage.preference, "language") { code ->
        if (AppLanguage.select(context, code)) {
            Sounder.refreshChannels(context)
            NotifierListener.instance?.updateStatusNote()
            context.findActivity()?.recreate()
        }
    }
}

/** Explains what is missing and leads to the permission list. */
@Composable
internal fun RequiredPermissions(dnd: DndState, open: () -> Unit) {
    SettingsGroup {
        Text(appString(R.string.required_permissions), style = MaterialTheme.typography.titleMedium)
        StatusLine(appString(R.string.notification_access), dnd.listener, appString(R.string.granted), appString(R.string.missing))
        if (!dnd.ready) StatusLine(appString(R.string.do_not_disturb_access), dnd.access, appString(R.string.granted), appString(R.string.missing))
        androidx.compose.material3.FilledTonalButton(onClick = open) { Text(appString(R.string.permissions)) }
    }
}

@Composable
private fun StatusLine(label: String, ok: Boolean, yes: String, no: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Text(if (ok) yes else no, color = if (ok) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelMedium)
    }
}

internal data class DndState(
    val active: Boolean,
    val access: Boolean,
    val listener: Boolean,
    val systemActive: Boolean,
    val needsAccess: Boolean,
) {
    /** Sound replacement has everything it needs apart from notification access. */
    val ready get() = access || !needsAccess
}

@Composable
internal fun rememberDndState(refresh: Int): DndState {
    val context = LocalContext.current
    fun snapshot() = DndState(Dnd.controlsSound(context), Dnd.hasAccess(context),
        NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName),
        Dnd.isActive(context), Dnd.needsAccess(context))
    // Muting original sounds does not change the Android mode, so no broadcast arrives.
    val silencing by com.sonara.app.service.NotifierListener.silencing.collectAsStateWithLifecycle()
    var state by remember(refresh, silencing) { mutableStateOf(snapshot()) }
    DisposableEffect(context, refresh, silencing) {
        val receiver = object : android.content.BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                if (intent.action == android.app.NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED) {
                    Dnd.syncExternalState(ctx)
                }
                state = snapshot()
            }
        }
        val filter = android.content.IntentFilter(android.app.NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED)
        filter.addAction(android.app.NotificationManager.ACTION_NOTIFICATION_POLICY_ACCESS_GRANTED_CHANGED)
        androidx.core.content.ContextCompat.registerReceiver(context, receiver, filter,
            androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED)
        onDispose { context.unregisterReceiver(receiver) }
    }
    return state
}

@Composable
private fun ThemeChoice() {
    val prefs = LocalContext.current.getSharedPreferences("sonara", 0)
    ChoiceRow(listOf("system" to appString(R.string.system_theme), "light" to appString(R.string.light), "dark" to appString(R.string.dark)), LocalAppearance.current.theme, "theme") {
        prefs.edit().putString("theme", it).apply()
    }
}

@Composable
private fun AppearanceSection() {
    val state = LocalAppearance.current
    val prefs = LocalContext.current.getSharedPreferences("sonara", 0)
    SubTitle(appString(R.string.theme))
    ThemeChoice()
    SubTitle(appString(R.string.language))
    LanguageChoice()
    SubTitle(appString(R.string.layout_density))
    ChoiceRow(listOf("compact" to appString(R.string.compact), "standard" to appString(R.string.standard)),
        if (state.compact) "compact" else "standard", "density") {
        prefs.edit().putBoolean("compact", it == "compact").apply()
    }
    NotificationPreview(state.compact)
    Hint(appString(R.string.settings_preview_hint))
    SubTitle(appString(R.string.notifications))
    RowGroup {
        SwitchRow(appString(R.string.group_by_app), state.groupApps, detail = appString(R.string.group_by_app_detail)) {
            prefs.edit().putBoolean("groupApps", it).apply()
        }
        SwitchRow(appString(R.string.hide_background), state.hideBackground,
            detail = appString(R.string.hide_background_detail)) {
            prefs.edit().putBoolean("hideBackground", it).apply()
        }
    }
    SubTitle(appString(R.string.home_blocks))
    RowGroup {
        SwitchRow(appString(R.string.today), state.homeToday, detail = appString(R.string.home_today_detail)) {
            prefs.edit().putBoolean("homeToday", it).apply()
        }
        SwitchRow(appString(R.string.needs_a_label), state.homeLabels, detail = appString(R.string.home_labels_detail)) {
            prefs.edit().putBoolean("homeLabels", it).apply()
        }
        SwitchRow(appString(R.string.recent), state.homeRecent, detail = appString(R.string.home_recent_detail)) {
            prefs.edit().putBoolean("homeRecent", it).apply()
        }
    }
    SubTitle(appString(R.string.control))
    RowGroup {
        SwitchRow(appString(R.string.show_rules_tab), state.rules,
            detail = appString(R.string.saved_rules_still_apply_when_the)) {
            prefs.edit().putBoolean("showRules", it).apply()
        }
    }
}

/** A decorative sample that shows how the chosen theme and density look. */
@Composable
private fun NotificationPreview(compact: Boolean) {
    val rows = listOf(
        Triple(R.string.settings_preview_name_1, R.string.settings_preview_text_1, com.sonara.app.data.Action.ALLOW) to "18:42",
        Triple(R.string.settings_preview_name_2, R.string.settings_preview_text_2, com.sonara.app.data.Action.ALLOW) to "18:15",
        Triple(R.string.settings_preview_name_3, R.string.settings_preview_text_3, com.sonara.app.data.Action.BLOCK) to "17:50",
    )
    RowGroup(Modifier.clearAndSetSemantics { }) {
        rows.forEach { (row, time) ->
            val (name, text, action) = row
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = if (compact) 7.dp else 12.dp),
                Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                Surface(shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.primaryContainer) {
                    Text(appString(name).take(1), Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                }
                Text(appString(name), style = MaterialTheme.typography.titleSmall, maxLines = 1)
                Text(appString(text), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Icon(actionIcon(action), null, Modifier.size(18.dp), tint = actionColor(action))
                Text(time, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

// General

@Composable
private fun WorkMode() {
    SubTitle(appString(R.string.alert_mode))
    ModePicker("work")
    Hint(appString(R.string.use_the_phone_s_volume_controls))
}

@Composable
internal fun SettingsGroup(content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Surface(shape = MaterialTheme.shapes.medium) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp),
            content = content)
    }
}

// Sound and vibration

@Composable
private fun SoundSection() {
    val context = LocalContext.current
    val prefs = remember { Prefs.get(context) }
    val scope = rememberCoroutineScope()
    var notificationUri by remember { mutableStateOf(prefs.notifSoundUri) }
    var candidate by remember { mutableStateOf<Uri?>(null) }
    fun select(value: String) {
        val previous = prefs.notifSoundUri
        prefs.notifSoundUri = value
        notificationUri = value
        deleteReplacedSound(context, previous)
        SoundLevel.refresh(context)
    }
    candidate?.let { uri ->
        ToneConfirm(uri, onDismiss = { candidate = null }) {
            scope.launch {
                val result = copySoundFile(context, uri)
                if (result != null) select(result)
                else Toast.makeText(context, appString(R.string.couldn_t_copy_the_file), Toast.LENGTH_SHORT).show()
                candidate = null
            }
        }
    }

    val notifPicker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            @Suppress("DEPRECATION")
            val uri = res.data?.getParcelableExtra<Uri>(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            if (uri != null) {
                select(if (RingtoneManager.isDefault(uri)) "" else uri.toString())
            }
        }
    }
    val notifFilePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        candidate = uri
    }

    WorkMode()
    SubTitle(appString(R.string.notification_tone))
    RowGroup {
        TonePlayer("settings", notificationUri)
        SoundOption(appString(R.string.choose_a_sound), appString(R.string.from_the_phone_s_sound_list), Icons.Outlined.MusicNote) {
            Sounder.stopPreview()
            notifPicker.launch(ringPickerIntent(RingtoneManager.TYPE_NOTIFICATION, prefs.notifSoundUri, appString(R.string.notification_sound_alt)))
        }
        SoundOption(appString(R.string.choose_an_audio_file), appString(R.string.from_phone_storage), Icons.Outlined.Description) {
            Sounder.stopPreview()
            notifFilePicker.launch(arrayOf("audio/*"))
        }
        if (notificationUri.isNotBlank()) {
            SoundOption(appString(R.string.restore_system_sound), appString(R.string.use_the_android_notification_tone),
                Icons.Outlined.Notifications) {
                Sounder.stopPreview()
                select("")
            }
        }
    }
    Hint(appString(R.string.choose_a_different_sound_for_each))
}

@Composable
private fun TestNotifications() {
    val context = LocalContext.current
    val prefs = remember { Prefs.get(context) }
    val scope = rememberCoroutineScope()
    var tests by remember { mutableStateOf(prefs.testNotifications) }
    RowGroup {
        SwitchRow(appString(R.string.test_notifications), tests, detail = appString(R.string.test_notifications_hint)) {
            tests = it
            prefs.testNotifications = it
        }
    }
    if (!tests) return
    SoftButton(appString(R.string.test_notification), Modifier.fillMaxWidth(), Icons.Outlined.Send) {
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { Sounder.testFullNotification(context) } }
                .onFailure { Toast.makeText(context, appString(R.string.check_sonara_permissions), Toast.LENGTH_SHORT).show() }
        }
    }
}

@Composable
internal fun SoundOption(title: String, detail: String, icon: ImageVector? = null, enabled: Boolean = true,
                         choose: () -> Unit) {
    ListRow(title, detail = detail, icon = icon, enabled = enabled, onClick = choose) { Chevron() }
}

// Night mode

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NightSection() {
    val context = LocalContext.current
    val prefs = remember { Prefs.get(context) }
    var nightEnabled by remember { mutableStateOf(prefs.nightEnabled) }
    var nightStart by remember { mutableIntStateOf(prefs.nightStart) }
    var nightEnd by remember { mutableIntStateOf(prefs.nightEnd) }
    var nightMode by remember { mutableStateOf(prefs.nightMode) }
    var pickStart by remember { mutableStateOf(false) }
    var pickEnd by remember { mutableStateOf(false) }

    RowGroup {
        SwitchRow(appString(R.string.use_schedule), nightEnabled,
            detail = appString(R.string.sonara_switches_allowed_notifications_to_silence),
            icon = Icons.Outlined.DarkMode) {
            nightEnabled = it; prefs.nightEnabled = it
            Modes.clearOverride(prefs)
            Sounder.showStatus(context)
        }
    }

    Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TimeTile(appString(R.string.settings_night_from), Modes.formatTime(nightStart), Modifier.weight(1f)) { pickStart = true }
        TimeTile(appString(R.string.settings_night_to), Modes.formatTime(nightEnd), Modifier.weight(1f)) { pickEnd = true }
    }

    SubTitle(appString(R.string.night_alert_mode))
    ChoiceRow(listOf(Modes.VIBRATE, Modes.SILENT).map { it to modeTitle(it) }, nightMode, "night-mode") { m ->
        nightMode = m; prefs.nightMode = m
        Modes.clearOverride(prefs); Sounder.showStatus(context)
    }
    Hint(
        appString(R.string.the_selected_mode_starts_automatically_at) +
                appString(R.string.a_manual_change_in_the_notification) +
                appString(R.string.the_schedule_then_resumes)
    )

    if (pickStart) TimePickDialog(nightStart, onDismiss = { pickStart = false }) {
        nightStart = it; prefs.nightStart = it; pickStart = false
        Modes.clearOverride(prefs); Sounder.showStatus(context)
    }
    if (pickEnd) TimePickDialog(nightEnd, onDismiss = { pickEnd = false }) {
        nightEnd = it; prefs.nightEnd = it; pickEnd = false
        Modes.clearOverride(prefs); Sounder.showStatus(context)
    }
}

@Composable
private fun TimeTile(label: String, time: String, modifier: Modifier, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = MaterialTheme.shapes.medium, modifier = modifier.fillMaxHeight()) {
        Column(Modifier.padding(14.dp)) {
            Hint(label)
            Text(time, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimePickDialog(initialMinutes: Int, onDismiss: () -> Unit, onConfirm: (Int) -> Unit) {
    val state = rememberTimePickerState(
        initialHour = initialMinutes / 60,
        initialMinute = initialMinutes % 60,
        is24Hour = true,
    )
    AlertDialog(
        onDismissRequest = onDismiss, shape = MaterialTheme.shapes.large,
        confirmButton = { MainButton(appString(R.string.ok)) { onConfirm(state.hour * 60 + state.minute) } },
        dismissButton = { PlainButton(appString(R.string.cancel), onClick = onDismiss) },
        text = { TimePicker(state = state) },
    )
}

// Machine learning

// Data and privacy

@Composable
private fun DataSection(onReset: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { Prefs.get(context) }
    val db = remember { Db.get(context) }
    val scope = rememberCoroutineScope()
    var autoPruneDays by remember { mutableIntStateOf(prefs.autoPruneDays) }
    var confirmClearAll by remember { mutableStateOf(false) }
    var confirmClearUnlabeled by remember { mutableStateOf(false) }
    var archiveLost by remember { mutableStateOf(prefs.archiveLost) }
    if (archiveLost) SettingsGroup {
        Text(appString(R.string.archive_lost_title), style = MaterialTheme.typography.titleMedium)
        Text(appString(R.string.archive_lost_text))
        PlainButton(appString(R.string.got_it)) {
            prefs.archiveLost = false
            archiveLost = false
        }
    }
    fun setAutoPrune(days: Int) {
        autoPruneDays = days
        prefs.autoPruneDays = days
    }
    SubTitle(appString(R.string.notifications))
    RowGroup {
        ListRow(appString(R.string.automatically_clear_unlabeled_entries)) {
            val title = appString(R.string.automatically_clear_unlabeled_entries)
            Switch(checked = autoPruneDays > 0, onCheckedChange = { setAutoPrune(if (it) 30 else 0) },
                modifier = Modifier.semantics { contentDescription = title })
        }
    }
    if (autoPruneDays > 0) {
        ChoiceRow(listOf(7, 30, 90).map { "$it" to appString(R.string.day_count, it) }, "$autoPruneDays", "prune") {
            setAutoPrune(it.toInt())
        }
    }
    Hint(appString(R.string.labeled_examples_are_kept_for_training))

    BackupPanel { autoPruneDays = prefs.autoPruneDays }

    SubTitle(appString(R.string.settings_cleanup))
    RowGroup {
        ListRow(appString(R.string.clear_unlabeled_entries), onClick = { confirmClearUnlabeled = true }) { Chevron() }
        ListRow(appString(R.string.clear_all_history), onClick = { confirmClearAll = true }) { Chevron() }
    }

    ResetPanel(enabled = true, onReset = onReset)

    fun clearHistory(delete: suspend () -> Unit) {
        scope.launch {
            val message = try {
                delete()
                R.string.history_cleared
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                R.string.couldn_t_clear_history
            }
            Toast.makeText(context, appString(message), Toast.LENGTH_SHORT).show()
        }
    }
    if (confirmClearUnlabeled) ConfirmDialog(
        appString(R.string.delete_all_unlabeled_entries),
        appString(R.string.labeled_entries_will_be_kept),
        onDismiss = { confirmClearUnlabeled = false },
    ) {
        clearHistory { db.notifDao().clearUnlabeled() }
        confirmClearUnlabeled = false
    }
    if (confirmClearAll) ConfirmDialog(
        appString(R.string.clear_all_history_alt),
        appString(R.string.all_entries_including_labeled_ones_will),
        onDismiss = { confirmClearAll = false },
    ) {
        clearHistory { db.notifDao().clearAll() }
        confirmClearAll = false
    }
}

@Composable
private fun ResetPanel(enabled: Boolean, onReset: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var confirm by remember { mutableStateOf(false) }
    var working by remember { mutableStateOf(false) }
    SubTitle(appString(R.string.start_over))
    PlainButton(appString(R.string.reset_all_data), Modifier.fillMaxWidth(), Icons.Outlined.Delete,
        enabled = enabled && !working, danger = true) { confirm = true }
    Hint(appString(R.string.delete_sonara_data_from_this_phone))
    if (confirm) AlertDialog(
        onDismissRequest = { if (!working) confirm = false }, shape = MaterialTheme.shapes.large,
        title = { Text(appString(R.string.reset_sonara)) },
        text = {
            Text(if (working) appString(R.string.clearing_data) else
                appString(R.string.permanently_delete_history_ml_labels_model) +
                appString(R.string.android_permissions_external_remain))
        },
        dismissButton = {
            PlainButton(appString(R.string.cancel), enabled = !working) { confirm = false }
        },
        confirmButton = {
            MainButton(appString(R.string.reset_everything), enabled = !working, danger = true) {
                working = true
                scope.launch {
                    val result = runCatching { com.sonara.app.logic.LocalReset.run(context) }
                    android.os.Handler(context.mainLooper).post {
                        working = false
                        confirm = false
                        Toast.makeText(context.applicationContext, if (result.isSuccess) appString(R.string.sonara_data_reset) else
                            appString(R.string.reset_failed_some_data_may_have), Toast.LENGTH_LONG).show()
                        if (result.isSuccess) onReset()
                    }
                }
            }
        }
    )
}

@Composable
internal fun ConfirmDialog(title: String, text: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss, shape = MaterialTheme.shapes.large,
        title = { Text(title, style = MaterialTheme.typography.titleLarge) },
        text = { Text(text) },
        confirmButton = { MainButton(appString(R.string.yes), danger = true, onClick = onConfirm) },
        dismissButton = { PlainButton(appString(R.string.cancel), onClick = onDismiss) },
    )
}

// Permissions

@Composable
internal fun rememberResumeCount(): Int {
    var refresh by remember { mutableIntStateOf(0) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) refresh++ }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    return refresh
}

@Composable
internal fun NotificationPermissions(refresh: Int, optional: @Composable () -> Unit = {}) {
    val context = LocalContext.current
    val state = rememberDndState(refresh)
    val policy = @Composable {
        PermissionRow(appString(R.string.do_not_disturb_access), state.access,
            appString(if (state.needsAccess) R.string.replace_notification_sounds else R.string.backup_way_to_mute),
            Icons.Outlined.NotificationsOff) {
            context.startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
        }
    }
    RowGroup {
        PermissionRow(appString(R.string.notification_access), state.listener, appString(R.string.read_and_filter_notifications),
            Icons.Outlined.Notifications) {
            context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
        if (state.needsAccess) policy()
    }
    SubTitle(appString(R.string.optional_permissions))
    val post = android.Manifest.permission.POST_NOTIFICATIONS
    var allowed by remember(refresh) { mutableStateOf(androidx.core.app.NotificationManagerCompat.from(context).areNotificationsEnabled()) }
    val permissions = remember { context.getSharedPreferences("permission-requests", 0) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        allowed = it
        if (it && NotifierListener.connected) Sounder.showStatus(context)
    }
    RowGroup {
        PermissionRow(appString(R.string.sonara_notifications), allowed, appString(R.string.show_the_current_mode_in_the),
            Icons.Outlined.MusicNote) {
            if (!allowed && android.os.Build.VERSION.SDK_INT >= 33 &&
                (!permissions.getBoolean(post, false) ||
                    context.findActivity()?.let {
                    androidx.core.app.ActivityCompat.shouldShowRequestPermissionRationale(it, post) } == true)) {
                permissions.edit().putBoolean(post, true).apply()
                launcher.launch(post)
            }
            else context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
        }
        if (!state.needsAccess) policy()
        optional()
    }
}

@Composable
private fun PermsSection() {
    val context = LocalContext.current
    val refresh = rememberResumeCount()
    LaunchedEffect(refresh) { Dnd.apply(context) }
    Hint(appString(R.string.revoke_in_android))
    SubTitle(appString(R.string.required_permissions))
    val batteryIgnored = remember(refresh) {
        (context.getSystemService(Context.POWER_SERVICE) as PowerManager)
            .isIgnoringBatteryOptimizations(context.packageName)
    }
    NotificationPermissions(refresh = refresh) {
        if (LocalAppearance.current.calls) {
            CallRoleAccess(rememberCallRole())
            ContactsAccess()
            CallHistoryAccess()
        }
        if (remember(refresh) { Prefs.get(context).callRingtone }) PhoneStateAccess()
    }
    SubTitle(appString(R.string.background_activity))
    RowGroup {
        PermissionRow(appString(R.string.unrestricted_battery_use), batteryIgnored, appString(R.string.prevent_delays_in_the_background),
            Icons.Outlined.BatteryFull) {
            if (batteryIgnored) context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            else
            context.startActivity(
                Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}"))
            )
        }
    }
}

// Shared controls

@Composable
internal fun SubTitle(text: String) {
    Text(text, Modifier.padding(start = 4.dp, top = 10.dp).semantics { heading() }, style = MaterialTheme.typography.titleSmall)
}

@Composable
internal fun Hint(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
internal fun SwitchRow(title: String, checked: Boolean, detail: String = "",
                       icon: ImageVector? = null, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    ListRow(title, detail = detail, icon = icon) {
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled,
            modifier = Modifier.testTag("toggle-$title").semantics { contentDescription = title })
    }
}

@Composable
internal fun AlertModeChips(mode: String, onChange: (String) -> Unit) {
    ChoiceRow(listOf("BOTH" to appString(R.string.sound_and_vibration), "SOUND" to appString(R.string.sound), "VIBRATE" to appString(R.string.vibrate)),
        mode, "alert", onChange)
}

/** One row of a [RowGroup]. A granted permission can be opened to revoke it in Android. */
@Composable
internal fun PermissionRow(title: String, granted: Boolean, detail: String = "", icon: ImageVector? = null, onClick: () -> Unit) {
    val context = LocalContext.current
    ListRow(title, detail = detail, icon = icon) {
        GrantState(granted, Modifier.testTag("permission-$title")) {
            runCatching(onClick).onFailure {
                context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:${context.packageName}")))
            }
        }
    }
}

internal fun ringName(context: Context, uriStr: String): String = when {
    uriStr.isBlank() -> appString(R.string.phone_s_system_sound)
    uriStr.startsWith("file:") -> Uri.parse(uriStr).lastPathSegment ?: appString(R.string.label_file)
    else -> runCatching {
        RingtoneManager.getRingtone(context, Uri.parse(uriStr))?.getTitle(context)
    }.getOrNull() ?: appString(R.string.selected_tone)
}

internal fun ringPickerIntent(type: Int, current: String, title: String): Intent =
    Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
        putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, type)
        putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, title)
        putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
        putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
        if (current.isBlank()) {
            putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, RingtoneManager.getDefaultUri(type))
        } else if (current.startsWith("content:")) {
            putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, Uri.parse(current))
        }
    }

/** Copy selected audio to private storage for reliable access. */
internal suspend fun copySoundFile(context: Context, uri: Uri, appPackage: String? = null): String? =
    withContext(Dispatchers.IO) {
        try {
            var name = "custom_sound.mp3"
            context.contentResolver.query(uri, null, null, null, null)?.use { c ->
                val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && c.moveToFirst()) c.getString(idx)?.let { name = it }
            }
            name = name.replace(Regex("[^A-Za-z0-9\\p{L}._-]"), "_")
            val dir = File(context.filesDir, "sounds").apply { mkdirs() }
            val folder = if (appPackage == null) dir else
                File(context.filesDir, "app-sounds/$appPackage").apply { mkdirs() }
            val safe = name.takeUnless { it.isBlank() || it == "." || it == ".." } ?: "audio"
            // A failed or empty copy must never damage a tone that is in use.
            val temp = File.createTempFile("sound", ".tmp", folder)
            try {
                val size = context.contentResolver.openInputStream(uri)?.use { input ->
                    temp.outputStream().use { input.copyTo(it) }
                } ?: return@withContext null
                check(size > 0)
                // Shared tones keep every copy apart, so one setting never overwrites the other.
                val dest = if (appPackage == null) unusedFile(folder, safe) else File(folder, safe)
                check(temp.renameTo(dest))
                Uri.fromFile(dest).toString()
            } finally {
                temp.delete()
            }
        } catch (_: Exception) {
            null
        }
    }

private fun unusedFile(folder: File, name: String): File {
    val dot = name.lastIndexOf('.').takeIf { it > 0 } ?: name.length
    return generateSequence(1) { it + 1 }
        .map { File(folder, if (it == 1) name else "${name.substring(0, dot)}_$it${name.substring(dot)}") }
        .first { !it.exists() }
}

/** Delete a replaced tone copy once no setting points at it. */
internal fun deleteReplacedSound(context: Context, previous: String) {
    if (!previous.startsWith("file:")) return
    if (previous in context.getSharedPreferences("sonara", 0).all.values) return
    runCatching {
        val file = File(requireNotNull(Uri.parse(previous).path)).canonicalFile
        if (file.startsWith(File(context.filesDir, "sounds").canonicalFile)) file.delete()
    }
}
