@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.sonara.app.ui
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
import android.app.role.RoleManager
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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text

import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.sonara.app.data.Action
import com.sonara.app.data.Db
import com.sonara.app.data.Prefs
import com.sonara.app.logic.FilterStatus
import com.sonara.app.logic.Modes
import com.sonara.app.service.Dnd
import com.sonara.app.service.NotifierListener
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
    DIAGNOSTICS(R.string.calls_and_diagnostics, R.string.service_status_performance_and_log, Icons.Outlined.Tune),
    PERMS(R.string.permissions, R.string.notifications_and_battery, Icons.Outlined.Security),
    GUIDE(R.string.how_sonara_works, R.string.guide_instructions_help, Icons.Outlined.HelpOutline);

    val title get() = appString(titleId)
    val subtitle get() = appString(subtitleId)
}

@Composable
fun SettingsScreen(modifier: Modifier = Modifier, onReset: () -> Unit = {}) {
    var sectionName by rememberSaveable { mutableStateOf<String?>(null) }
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
            SettingsRoot(modifier) { sectionName = it.name }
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
                Text(page.title, style = MaterialTheme.typography.titleLarge)
            }
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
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
                        CallsSection()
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
private fun SettingsRoot(modifier: Modifier, onOpen: (Section) -> Unit) {
    val context = LocalContext.current
    val prefs = remember { Prefs.get(context) }
    var enabled by remember { mutableStateOf(prefs.enabled) }
    var quietMode by remember { mutableStateOf(prefs.quietMode) }
    DisposableEffect(context) {
        val store = context.getSharedPreferences("sonara", 0)
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == null || key == "quietMode") quietMode = prefs.quietMode
            if (key == null || key == "enabled") enabled = prefs.enabled
        }
        store.registerOnSharedPreferenceChangeListener(listener)
        onDispose { store.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        PageTitle(appString(R.string.settings))
        var search by rememberSaveable { mutableStateOf("") }
        SearchBox(search, appString(R.string.search_settings)) { search = it }
        val refresh = rememberResumeCount()
        LaunchedEffect(refresh) {
            Dnd.apply(context)
            quietMode = prefs.quietMode
        }
        val dnd = rememberDndState(refresh)
        val connected by NotifierListener.connection.collectAsState()
        val mode = remember(refresh) { Modes.notificationMode(prefs) }
        val status = FilterStatus.resolve(
            enabled = enabled, connected = connected, quietMode = quietMode,
            controlsSound = dnd.active, systemDndActive = dnd.systemActive,
            night = remember(refresh) { Modes.isNightNow(prefs) && !Modes.overrideActive(prefs) },
        )
        Surface(shape = MaterialTheme.shapes.large, contentColor = Color.White) {
            Box {
                SignalBackdrop(status !in setOf(FilterStatus.OFF, FilterStatus.DISCONNECTED,
                    FilterStatus.PAUSED, FilterStatus.OTHER_DND), Modifier.matchParentSize())
                Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(appString(R.string.notification_filtering), fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.titleLarge)
                        Text(when (status) {
                            FilterStatus.OFF -> appString(R.string.off)
                            FilterStatus.DISCONNECTED -> appString(R.string.notification_service_disconnected)
                            FilterStatus.DO_NOT_DISTURB -> appString(R.string.do_not_disturb)
                            FilterStatus.OTHER_DND -> appString(R.string.another_quiet_mode_is_already_active)
                            FilterStatus.PAUSED -> appString(R.string.sound_replacement_paused)
                            FilterStatus.NIGHT -> appString(R.string.night_mode_until,
                                Modes.formatTime(prefs.nightEnd), modeTitle(mode))
                            FilterStatus.ACTIVE -> appString(R.string.current_mode, modeTitle(mode))
                        }, Modifier.padding(top = 6.dp).testTag("filter-status"),
                            style = MaterialTheme.typography.bodyMedium)
                        if (status == FilterStatus.PAUSED && dnd.access) {
                            androidx.compose.material3.FilledTonalButton(
                                onClick = {
                                    Dnd.apply(context, start = true)
                                    NotifierListener.instance?.updateStatusNote()
                                },
                                modifier = Modifier.padding(top = 8.dp).testTag("resume-sound-replacement"),
                            ) { Text(appString(R.string.resume_sound_replacement)) }
                        }
                    }
                    Switch(checked = enabled, onCheckedChange = {
                        enabled = it; prefs.enabled = it
                        Dnd.apply(context, start = it)
                        NotifierListener.instance?.updateStatusNote()
                        NotifierListener.requestSweep()
                    })
                }
            }
        }
        DoNotDisturbCard(
            checked = quietMode,
            hasAccess = dnd.access && dnd.listener,
            onToggle = {
                quietMode = it
                prefs.quietMode = it
                Dnd.apply(context, start = it)
                NotifierListener.instance?.updateStatusNote()
                NotifierListener.requestSweep()
            },
        )
        if (dnd.listener && dnd.access) {
            androidx.compose.material3.FilledTonalButton(onClick = { onOpen(Section.PERMS) }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Outlined.CheckCircle, null)
                Spacer(Modifier.width(8.dp))
                Text(appString(R.string.required_permissions_granted))
            }
        } else SettingsGroup {
            Text(appString(R.string.required_permissions), style = MaterialTheme.typography.titleMedium)
            StatusLine(appString(R.string.notification_access), dnd.listener, appString(R.string.granted), appString(R.string.missing))
            StatusLine(appString(R.string.do_not_disturb_access), dnd.access, appString(R.string.granted), appString(R.string.missing))
            androidx.compose.material3.FilledTonalButton(onClick = { onOpen(Section.PERMS) }) { Text(appString(R.string.permissions)) }
        }
        val groups = listOf(
            appString(R.string.notifications) to listOf(Section.SOUND, Section.NIGHT),
            appString(R.string.learning) to listOf(Section.ML, Section.STATS),
            appString(R.string.system_settings) to listOf(Section.APPEARANCE, Section.DATA, Section.DIAGNOSTICS, Section.GUIDE)
        )
        val showLanguage = listOf("Мова", "Language", "Українська", "English")
            .any { it.contains(search.trim(), ignoreCase = true) }
        var found = showLanguage
        for ((name, entries) in groups) {
            val matches = entries.filter { "$name ${it.title} ${it.subtitle}".contains(search.trim(), true) }
            if (matches.isEmpty()) continue
            found = true
            SubTitle(name)
            matches.forEach { s ->
                Card(
                    onClick = { onOpen(s) },
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    ),
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Surface(shape = androidx.compose.foundation.shape.CircleShape,
                            color = MaterialTheme.colorScheme.primaryContainer) {
                            Icon(s.icon, null, Modifier.padding(10.dp), tint = MaterialTheme.colorScheme.primary)
                        }
                        Spacer(Modifier.width(14.dp))
                        Text(s.title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                        Icon(
                            Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        if (showLanguage) {
            SubTitle(appString(R.string.language))
            ChoiceRow(listOf("system" to appString(R.string.system_theme), "uk" to "Українська", "en" to "English"),
                AppLanguage.preference, "language") { code ->
                if (AppLanguage.select(context, code)) {
                    Sounder.refreshChannels(context)
                    NotifierListener.instance?.updateStatusNote()
                    generateSequence(context) { (it as? android.content.ContextWrapper)?.baseContext }
                        .filterIsInstance<android.app.Activity>().first().recreate()
                }
            }
        }
        if (!found) Hint(appString(R.string.no_results_try_sound_theme_or))
        Spacer(Modifier.padding(bottom = 12.dp))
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

@Composable
private fun DoNotDisturbCard(checked: Boolean, hasAccess: Boolean, onToggle: (Boolean) -> Unit) {
    val container = if (checked) MaterialTheme.colorScheme.primaryContainer
        else MaterialTheme.colorScheme.surface
    val content = if (checked) MaterialTheme.colorScheme.onPrimaryContainer
        else MaterialTheme.colorScheme.onSurface
    Surface(shape = MaterialTheme.shapes.medium, color = container, contentColor = content) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                shape = androidx.compose.foundation.shape.CircleShape,
                color = if (checked) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.secondaryContainer,
            ) {
                Icon(
                    if (checked) Icons.Outlined.DoNotDisturbOn else Icons.Outlined.DoNotDisturbOff,
                    contentDescription = null,
                    modifier = Modifier.padding(9.dp),
                    tint = if (checked) MaterialTheme.colorScheme.onPrimary
                        else MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(appString(R.string.do_not_disturb), style = MaterialTheme.typography.titleMedium)
                Text(
                    when {
                        checked && !hasAccess -> appString(R.string.quiet_mode_missing_access)
                        checked -> appString(R.string.quiet_mode_subtitle_on)
                        else -> appString(R.string.quiet_mode_subtitle_off)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (checked && !hasAccess) MaterialTheme.colorScheme.error
                        else content.copy(alpha = 0.8f),
                )
            }
            Spacer(Modifier.width(8.dp))
            Switch(
                checked = checked,
                onCheckedChange = onToggle,
                modifier = Modifier.testTag("quiet-mode-switch"),
            )
        }
    }
}

private data class DndState(
    val active: Boolean,
    val access: Boolean,
    val listener: Boolean,
    val systemActive: Boolean,
)

@Composable
private fun rememberDndState(refresh: Int): DndState {
    val context = LocalContext.current
    fun snapshot() = DndState(Dnd.controlsSound(context), Dnd.hasAccess(context),
        NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName),
        Dnd.isActive(context))
    var state by remember(refresh) { mutableStateOf(snapshot()) }
    DisposableEffect(context, refresh) {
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
private fun AppearanceSection() {
    val state = LocalAppearance.current
    val prefs = LocalContext.current.getSharedPreferences("sonara", 0)
    SubTitle(appString(R.string.theme))
    ChoiceRow(listOf("system" to appString(R.string.system_theme), "light" to appString(R.string.light), "dark" to appString(R.string.dark)), state.theme, "theme") {
        prefs.edit().putString("theme", it).apply()
    }
    SubTitle(appString(R.string.layout_density))
    ChoiceRow(listOf("compact" to appString(R.string.compact), "standard" to appString(R.string.standard)),
        if (state.compact) "compact" else "standard", "density") {
        prefs.edit().putBoolean("compact", it == "compact").apply()
    }
    SwitchRow(appString(R.string.show_rules_tab), state.rules) {
        prefs.edit().putBoolean("showRules", it).apply()
    }
    Hint(appString(R.string.saved_rules_still_apply_when_the))
}

// General

@Composable
private fun WorkMode() {
    val context = LocalContext.current
    val prefs = Prefs.get(context)
    val refresh = rememberResumeCount()
    var mode by remember(refresh) { mutableStateOf(Modes.notificationMode(prefs)) }
    DisposableEffect(context, refresh) {
        val store = context.getSharedPreferences("sonara", 0)
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
            mode = Modes.notificationMode(prefs)
        }
        store.registerOnSharedPreferenceChangeListener(listener)
        onDispose { store.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    SubTitle(appString(R.string.alert_mode))
    SettingsGroup {
        val options = listOf(Modes.NORMAL to Icons.Outlined.VolumeUp, Modes.VIBRATE to Icons.Outlined.Vibration,
            Modes.BOTH to Icons.Outlined.NotificationsActive, Modes.SILENT to Icons.Outlined.NotificationsOff)
        options.chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for ((key, icon) in pair) {
                    val selected = key == mode
                    val colors = MaterialTheme.colorScheme
                    val background by animateColorAsState(if (selected) colors.primary else colors.secondaryContainer,
                        tween(160), label = "mode")
                    Surface(selected = selected, onClick = {
                        Modes.applyManual(prefs, key)
                        mode = key
                        NotifierListener.instance?.updateStatusNote()
                    }, modifier = Modifier.weight(1f).fillMaxHeight().testTag("work-$key"),
                        shape = MaterialTheme.shapes.medium, color = background,
                        contentColor = if (selected) colors.onPrimary else colors.onSecondaryContainer) {
                        Column(Modifier.heightIn(min = 76.dp).padding(6.dp), verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(icon, null)
                            Spacer(Modifier.height(4.dp))
                            Text(Modes.label(key), style = MaterialTheme.typography.labelLarge,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                        }
                    }
                }
            }
        }
        Hint(appString(R.string.use_the_phone_s_volume_controls))
    }
}

@Composable
private fun CallsSection() {
    val prefs = Prefs.get(LocalContext.current)
    SettingsGroup {
        SwitchRow(appString(R.string.call_filtering), LocalAppearance.current.calls) { prefs.callsEnabled = it }
        if (LocalAppearance.current.calls) CallAccess()
        else Hint(appString(R.string.turn_on_to_manage_call_filtering))
    }
}

@Composable
internal fun SettingsGroup(content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Surface(shape = MaterialTheme.shapes.medium) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp),
            content = content)
    }
}

// Sound and vibration

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SoundSection() {
    val context = LocalContext.current
    val prefs = remember { Prefs.get(context) }
    val scope = rememberCoroutineScope()
    var ringInDnd by remember { mutableStateOf(prefs.ringInDnd) }
    var callAlertMode by remember { mutableStateOf(prefs.callAlertMode) }
    var callRingName by remember { mutableStateOf(ringName(context, prefs.callRingUri)) }
    var notificationUri by remember { mutableStateOf(prefs.notifSoundUri) }
    var candidate by remember { mutableStateOf<Uri?>(null) }
    candidate?.let { uri ->
        ToneConfirm(uri, onDismiss = { candidate = null }) {
            scope.launch {
                val result = copySoundFile(context, uri)
                if (result != null) {
                    prefs.notifSoundUri = result
                    notificationUri = result
                } else Toast.makeText(context, appString(R.string.couldn_t_copy_the_file), Toast.LENGTH_SHORT).show()
                candidate = null
            }
        }
    }

    val callPicker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            @Suppress("DEPRECATION")
            val uri = res.data?.getParcelableExtra<Uri>(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            prefs.callRingUri = uri?.toString().orEmpty()
            callRingName = ringName(context, prefs.callRingUri)
        }
    }
    val notifPicker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            @Suppress("DEPRECATION")
            val uri = res.data?.getParcelableExtra<Uri>(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            if (uri != null) {
                notificationUri = if (RingtoneManager.isDefault(uri)) "" else uri.toString()
                prefs.notifSoundUri = notificationUri
            }
        }
    }
    val callFilePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let {
            scope.launch {
                val dest = copySoundFile(context, it)
                if (dest != null) {
                    prefs.callRingUri = dest
                    callRingName = ringName(context, dest)
                } else Toast.makeText(context, appString(R.string.couldn_t_read_the_file), Toast.LENGTH_SHORT).show()
            }
        }
    }
    val notifFilePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        candidate = uri
    }

    if (LocalAppearance.current.calls) SettingsGroup {
        SwitchRow(appString(R.string.sonara_ringtone_for_incoming_calls), ringInDnd) {
            ringInDnd = it; prefs.ringInDnd = it
        }
        Hint(appString(R.string.use_the_phone_s_ring_volume))
        SubTitle(appString(R.string.incoming_call))
        AlertModeChips(callAlertMode) { callAlertMode = it; prefs.callAlertMode = it }
        Hint(appString(R.string.ringtone, callRingName))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = {
                callPicker.launch(ringPickerIntent(RingtoneManager.TYPE_RINGTONE, prefs.callRingUri, appString(R.string.ringtone_alt)))
            }) { Text(appString(R.string.system_theme)) }
            OutlinedButton(onClick = { callFilePicker.launch(arrayOf("audio/*")) }) { Text(appString(R.string.custom_file)) }
            OutlinedButton(onClick = {
                prefs.callRingUri = ""; callRingName = ringName(context, "")
            }) { Text(appString(R.string.restore_system_sound)) }
            OutlinedButton(onClick = {
                if (!Sounder.testCall(context)) {
                    Toast.makeText(context, appString(R.string.couldn_t_play_sound), Toast.LENGTH_SHORT).show()
                }
            }) { Text(appString(R.string.label_test)) }
        }

    }
    WorkMode()
    SubTitle(appString(R.string.notification_tone))
    SettingsGroup {
        TonePlayer("settings", notificationUri)
        Hint(appString(R.string.choose_a_different_sound_for_each))
        if (notificationUri.isNotBlank()) {
            SoundOption(appString(R.string.restore_system_sound), appString(R.string.use_the_android_notification_tone)) {
                Sounder.stopPreview()
                prefs.notifSoundUri = ""
                notificationUri = ""
            }
        }
        SoundOption(appString(R.string.choose_a_sound), appString(R.string.from_the_phone_s_sound_list)) {
            Sounder.stopPreview()
            notifPicker.launch(ringPickerIntent(RingtoneManager.TYPE_NOTIFICATION, prefs.notifSoundUri, appString(R.string.notification_sound_alt)))
        }
        SoundOption(appString(R.string.choose_an_audio_file), appString(R.string.from_phone_storage)) {
            Sounder.stopPreview()
            notifFilePicker.launch(arrayOf("audio/*"))
        }
    }
    SubTitle(appString(R.string.testing))
    SettingsGroup {
        var tests by remember { mutableStateOf(prefs.testNotifications) }
        SwitchRow(appString(R.string.test_notifications), tests) {
            tests = it
            prefs.testNotifications = it
        }
        if (!tests) return@SettingsGroup
        Button(modifier = Modifier.fillMaxWidth(), onClick = {
            scope.launch {
                runCatching { withContext(Dispatchers.IO) { Sounder.testFullNotification(context) } }
                    .onFailure { Toast.makeText(context, appString(R.string.check_sonara_permissions), Toast.LENGTH_SHORT).show() }
            }
        }) { Text(appString(R.string.test_notification)) }
    }
}

@Composable
internal fun SoundOption(title: String, detail: String, enabled: Boolean = true, choose: () -> Unit) {
    Surface(onClick = choose, enabled = enabled, modifier = Modifier.padding(vertical = 3.dp), shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceVariant) {
        Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Hint(detail)
            }
            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null)
        }
    }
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
    var callsWhitelist by remember { mutableStateOf(prefs.nightCallsWhitelistOnly) }
    var pickStart by remember { mutableStateOf(false) }
    var pickEnd by remember { mutableStateOf(false) }

    Hint(appString(R.string.sonara_switches_allowed_notifications_to_silence))
    SwitchRow(appString(R.string.use_schedule), nightEnabled) {
        nightEnabled = it; prefs.nightEnabled = it
        Modes.clearOverride(prefs)
        Sounder.showStatus(context)
    }
    Hint(
        appString(R.string.the_selected_mode_starts_automatically_at) +
                appString(R.string.a_manual_change_in_the_notification) +
                appString(R.string.the_schedule_then_resumes)
    )

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedButton(onClick = { pickStart = true }) { Text(appString(R.string.night_start, Modes.formatTime(nightStart))) }
        OutlinedButton(onClick = { pickEnd = true }) { Text(appString(R.string.night_end, Modes.formatTime(nightEnd))) }
    }

    SubTitle(appString(R.string.night_alert_mode))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(Modes.VIBRATE, Modes.SILENT).forEach { m ->
            FilterChip(selected = nightMode == m, onClick = {
                nightMode = m; prefs.nightMode = m
                Modes.clearOverride(prefs); Sounder.showStatus(context)
            }, label = { Text(modeTitle(m)) })
        }
    }

    if (LocalAppearance.current.calls) {
        SwitchRow(appString(R.string.only_allowed_calls_at_night), callsWhitelist) {
            callsWhitelist = it; prefs.nightCallsWhitelistOnly = it
        }
        Hint(appString(R.string.at_night_only_numbers_with_an))

    }
    if (pickStart) TimePickDialog(nightStart, onDismiss = { pickStart = false }) {
        nightStart = it; prefs.nightStart = it; pickStart = false
        Modes.clearOverride(prefs); Sounder.showStatus(context)
    }
    if (pickEnd) TimePickDialog(nightEnd, onDismiss = { pickEnd = false }) {
        nightEnd = it; prefs.nightEnd = it; pickEnd = false
        Modes.clearOverride(prefs); Sounder.showStatus(context)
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
        onDismissRequest = onDismiss,
        confirmButton = {
            androidx.compose.material3.FilledTonalButton(onClick = { onConfirm(state.hour * 60 + state.minute) }) { Text(appString(R.string.ok)) }
        },
        dismissButton = { androidx.compose.material3.FilledTonalButton(onClick = onDismiss) { Text(appString(R.string.cancel)) } },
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
    BackupPanel { autoPruneDays = prefs.autoPruneDays }

    SubTitle(appString(R.string.notifications))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(appString(R.string.automatically_clear_unlabeled_entries), modifier = Modifier.weight(1f))
        Switch(checked = autoPruneDays > 0, onCheckedChange = {
            autoPruneDays = if (it) 30 else 0; prefs.autoPruneDays = autoPruneDays
        })
    }
    if (autoPruneDays > 0) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(7, 30, 90).forEach { d ->
                FilterChip(selected = autoPruneDays == d, onClick = {
                    autoPruneDays = d; prefs.autoPruneDays = d
                }, label = { Text(appString(R.string.day_count, d)) })
            }
        }
    }
    Hint(appString(R.string.labeled_examples_are_kept_for_training))

    OutlinedButton(onClick = { confirmClearUnlabeled = true }) { Text(appString(R.string.clear_unlabeled_entries)) }
    OutlinedButton(
        onClick = { confirmClearAll = true },
        colors = androidx.compose.material3.ButtonDefaults.outlinedButtonColors(
            contentColor = MaterialTheme.colorScheme.error
        ),
    ) { Text(appString(R.string.clear_all_history)) }

    ResetPanel(enabled = true, onReset = onReset)

    if (confirmClearUnlabeled) ConfirmDialog(
        appString(R.string.delete_all_unlabeled_entries),
        appString(R.string.labeled_entries_will_be_kept),
        onDismiss = { confirmClearUnlabeled = false },
    ) {
        scope.launch { db.notifDao().clearUnlabeled() }
        confirmClearUnlabeled = false
    }
    if (confirmClearAll) ConfirmDialog(
        appString(R.string.clear_all_history_alt),
        appString(R.string.all_entries_including_labeled_ones_will),
        onDismiss = { confirmClearAll = false },
    ) {
        scope.launch { db.notifDao().clearAll() }
        confirmClearAll = false
    }
}

@Composable
private fun ResetPanel(enabled: Boolean, onReset: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var confirm by remember { mutableStateOf(false) }
    var working by remember { mutableStateOf(false) }
    val danger = androidx.compose.material3.ButtonDefaults.buttonColors(
        containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError)
    SubTitle(appString(R.string.start_over))
    SettingsGroup {
        Hint(appString(R.string.delete_sonara_data_from_this_phone))
        Button(enabled = enabled && !working, colors = danger, modifier = Modifier.fillMaxWidth(),
            onClick = { confirm = true }) { Text(appString(R.string.reset_all_data)) }
    }
    if (confirm) AlertDialog(
        onDismissRequest = { if (!working) confirm = false },
        title = { Text(appString(R.string.reset_sonara)) },
        text = {
            Text(if (working) appString(R.string.clearing_data) else
                appString(R.string.permanently_delete_history_ml_labels_model) +
                appString(R.string.android_permissions_app_lock_encryption_external))
        },
        dismissButton = {
            androidx.compose.material3.FilledTonalButton(enabled = !working, onClick = { confirm = false }) { Text(appString(R.string.cancel)) }
        },
        confirmButton = {
            Button(enabled = !working, colors = danger, onClick = {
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
            }) { Text(appString(R.string.reset_everything)) }
        }
    )
}

@Composable
internal fun ConfirmDialog(title: String, text: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = { Button(onClick = onConfirm) { Text(appString(R.string.yes)) } },
        dismissButton = { androidx.compose.material3.FilledTonalButton(onClick = onDismiss) { Text(appString(R.string.cancel)) } },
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
internal fun NotificationPermissions(refresh: Int) {
    val context = LocalContext.current
    val state = rememberDndState(refresh)
    PermissionRow(appString(R.string.notification_access), state.listener, appString(R.string.read_and_filter_notifications)) {
        context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
    }
    PermissionRow(appString(R.string.do_not_disturb_access), state.access, appString(R.string.replace_notification_sounds)) {
        context.startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
    }
    SubTitle(appString(R.string.optional_permissions))
    val post = android.Manifest.permission.POST_NOTIFICATIONS
    var allowed by remember(refresh) { mutableStateOf(androidx.core.app.NotificationManagerCompat.from(context).areNotificationsEnabled()) }
    val permissions = remember { context.getSharedPreferences("permission-requests", 0) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it }
    PermissionRow(appString(R.string.sonara_notifications), allowed, appString(R.string.show_the_current_mode_in_the)) {
        if (!allowed && android.os.Build.VERSION.SDK_INT >= 33 &&
            (!permissions.getBoolean(post, false) ||
                androidx.core.app.ActivityCompat.shouldShowRequestPermissionRationale(context as android.app.Activity, post))) {
            permissions.edit().putBoolean(post, true).apply()
            launcher.launch(post)
        }
        else context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
    }
}

@Composable
private fun PermsSection() {
    val context = LocalContext.current
    val refresh = rememberResumeCount()
    LaunchedEffect(refresh) { Dnd.apply(context) }
    SubTitle(appString(R.string.required_permissions))
    NotificationPermissions(refresh = refresh)
    val batteryIgnored = remember(refresh) {
        (context.getSystemService(Context.POWER_SERVICE) as PowerManager)
            .isIgnoringBatteryOptimizations(context.packageName)
    }

    if (LocalAppearance.current.calls) CallAccess()
    SubTitle(appString(R.string.background_activity))
    PermissionRow(appString(R.string.unrestricted_battery_use), batteryIgnored, appString(R.string.prevent_delays_in_the_background)) {
        if (batteryIgnored) context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        else
        context.startActivity(
            Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}"))
        )
    }
    HorizontalDivider(Modifier.padding(vertical = 4.dp))

}

// Shared controls

@Composable
internal fun SubTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.padding(top = 10.dp),
    )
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
internal fun SwitchRow(title: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange, modifier = Modifier.testTag("toggle-$title"))
    }
}

@Composable
private fun AlertModeChips(mode: String, onChange: (String) -> Unit) {
    ChoiceRow(listOf("BOTH" to appString(R.string.sound_and_vibration), "SOUND" to appString(R.string.sound), "VIBRATE" to appString(R.string.vibrate)),
        mode, "alert", onChange)
}

@Composable
private fun PermissionRow(title: String, granted: Boolean, detail: String = "", onClick: () -> Unit) {
    val context = LocalContext.current
    SettingsGroup {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            Surface(shape = MaterialTheme.shapes.medium, color = if (granted)
                MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.secondaryContainer) {
                Text(if (granted) appString(R.string.granted) else appString(R.string.missing), Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    style = MaterialTheme.typography.labelMedium)
            }
        }
        if (detail.isNotEmpty()) Hint(detail)
        androidx.compose.material3.FilledTonalButton(
                modifier = Modifier.fillMaxWidth().testTag("permission-$title"),
                onClick = {
                    runCatching(onClick).onFailure {
                        context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.parse("package:${context.packageName}")))
                    }
                }
        ) { Text(if (granted) appString(R.string.revoke_in_android) else appString(R.string.grant)) }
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
            val dest = File(folder, name.takeUnless { it.isBlank() || it == "." || it == ".." } ?: "audio")
            context.contentResolver.openInputStream(uri)?.use { input ->
                if (appPackage == null) dest.outputStream().use { input.copyTo(it) }
                else {
                    val temp = File.createTempFile("sound", ".tmp", folder)
                    try {
                        val size = temp.outputStream().use { input.copyTo(it) }
                        check(size > 0 && temp.renameTo(dest))
                    } finally {
                        temp.delete()
                    }
                }
            } ?: return@withContext null
            Uri.fromFile(dest).toString()
        } catch (_: Exception) {
            null
        }
    }

@Composable
internal fun CallAccess() {
    val context = LocalContext.current
    val manager = context.getSystemService(RoleManager::class.java)
    val role = RoleManager.ROLE_CALL_SCREENING
    val refresh = rememberResumeCount()
    var returned by rememberSaveable { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        returned = true
    }
    val available = manager?.isRoleAvailable(role) == true
    val held = remember(refresh, returned) { available && manager?.isRoleHeld(role) == true }
    Hint(appString(R.string.android_allows_one_caller_id_and))
    if (available) {
        PermissionRow(appString(R.string.caller_id), held) {
            if (held) context.startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))
            else runCatching { launcher.launch(requireNotNull(manager).createRequestRoleIntent(role)) }
                .onFailure { returned = true }
        }
    }
    if (!held && (returned || !available)) {
        Hint(appString(R.string.access_not_granted_in_default_apps))
        OutlinedButton(onClick = {
            runCatching { context.startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)) }
                .onFailure { Toast.makeText(context, appString(R.string.open_the_phone_s_app_settings), Toast.LENGTH_LONG).show() }
        }) { Text(appString(R.string.default_apps)) }
    }
    val permission = android.Manifest.permission.READ_PHONE_STATE
    var phoneGranted by remember(refresh) { mutableStateOf(
        context.checkSelfPermission(permission) == android.content.pm.PackageManager.PERMISSION_GRANTED) }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { phoneGranted = it }
    PermissionRow(appString(R.string.phone_state_for_sonara_ringtone),
        phoneGranted) {
        if (phoneGranted) context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:${context.packageName}")))
        else request.launch(permission)
    }
    Hint(appString(R.string.manage_numbers_and_patterns_in_rules))
}
