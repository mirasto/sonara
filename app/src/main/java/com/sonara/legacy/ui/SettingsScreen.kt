@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.sonara.legacy.ui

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
import androidx.biometric.BiometricManager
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
import androidx.compose.material3.TextButton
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
import com.sonara.legacy.data.Action
import com.sonara.legacy.data.Db
import com.sonara.legacy.data.Prefs
import com.sonara.legacy.logic.Modes
import com.sonara.legacy.service.Dnd
import com.sonara.legacy.service.NotifierListener
import com.sonara.legacy.service.Sounder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.system.exitProcess

// Settings categories and detail screens

private fun modeTitle(mode: String) = Modes.label(mode)

private enum class Section(val title: String, val subtitle: String, val icon: ImageVector) {
    CALLS("Фільтрація дзвінків", "Доступ і правила номерів", Icons.Outlined.Security),
    APPEARANCE("Оформлення", "Тема та вкладка правил", Icons.Outlined.Tune),
    GENERAL("Основні", "Режим роботи та фільтрація дзвінків", Icons.Outlined.Tune),
    SOUND("Звук", "Мелодія, вібрація та відтворення", Icons.Outlined.NotificationsActive),
    NIGHT("Нічний режим", "Тиша за розкладом", Icons.Outlined.DarkMode),
    ML("Машинне навчання", "Захист, пороги й перевірка точності", Icons.Outlined.Psychology),
    STATS("Статистика", "Сповіщення за часом і застосунками", Icons.Outlined.BarChart),
    DATA("Дані та приватність", "Архів, резервні копії та захист", Icons.Outlined.Storage),
    DIAGNOSTICS("Діагностика", "Стан служби, продуктивність і журнал", Icons.Outlined.Tune),
    PERMS("Дозволи", "Сповіщення й батарея", Icons.Outlined.Security),
}

@Composable
fun SettingsScreen(modifier: Modifier = Modifier, onReset: () -> Unit = {}) {
    var sectionName by rememberSaveable { mutableStateOf<String?>(null) }
    val section = sectionName?.let { runCatching { Section.valueOf(it) }.getOrNull() }
    var fromGeneral by rememberSaveable { mutableStateOf(false) }
    fun back() {
        sectionName = if (fromGeneral) Section.GENERAL.name else null
        fromGeneral = false
    }
    BackHandler(enabled = section != null) { back() }

    val rootState = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    val generalScroll = rememberScrollState()
    if (section == null) {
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
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Назад")
                }
                Text(section.title, style = MaterialTheme.typography.titleLarge)
            }
            Column(
                Modifier.fillMaxSize().verticalScroll(if (section == Section.GENERAL) generalScroll else androidx.compose.runtime.key(section) { rememberScrollState() })
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                when (section) {
                    Section.CALLS -> CallAccess()
                    Section.APPEARANCE -> AppearanceSection()
                    Section.GENERAL -> GeneralSection { fromGeneral = true; sectionName = Section.SOUND.name }
                    Section.SOUND -> SoundSection()
                    Section.NIGHT -> NightSection()
                    Section.ML -> MlSection()
                    Section.STATS -> StatisticsSection()
                    Section.DATA -> DataSection(onReset)
                    Section.DIAGNOSTICS -> DiagnosticsSection()
                    Section.PERMS -> PermsSection()
                }
                Spacer(Modifier.padding(bottom = 24.dp))
            }
        }
    }
}

@Composable
private fun SettingsRoot(modifier: Modifier, onOpen: (Section) -> Unit) {
    val context = LocalContext.current
    val prefs = remember { Prefs.get(context) }
    var enabled by remember { mutableStateOf(prefs.enabled) }

    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        PageTitle("Налаштування")
        var search by rememberSaveable { mutableStateOf("") }
        SearchBox(search, "Пошук у налаштуваннях") { search = it }
        val refresh = rememberResumeCount()
        val dnd = rememberDndState(refresh)
        val connected by NotifierListener.connection.collectAsState()
        val mode = remember(refresh) { Modes.notificationMode(prefs) }
        Surface(shape = MaterialTheme.shapes.large, contentColor = Color.White) {
            Box {
                SignalBackdrop(enabled && connected, Modifier.matchParentSize())
                Row(Modifier.fillMaxWidth().padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(when {
                            !enabled -> "Фільтрацію вимкнено"
                            !connected -> "Немає підключення"
                            else -> "Sonara працює"
                        }, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleLarge)
                        Text(when {
                            !enabled -> "Увімкніть для обробки сповіщень"
                            !connected -> "Перевірте доступ до сповіщень"
                            !prefs.dndMode || !dnd.active || !dnd.access -> "Заміна звуку неактивна"
                            else -> "Режим роботи · ${modeTitle(mode)}"
                        }, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodyMedium)
                    }
                    Switch(checked = enabled, onCheckedChange = {
                        enabled = it; prefs.enabled = it
                        Dnd.apply(context)
                        NotifierListener.instance?.updateStatusNote()
                    })
                }
            }
        }
        SettingsGroup {
            Text("Стан Sonara", style = MaterialTheme.typography.titleMedium)
            StatusLine("Служба сповіщень", connected, "Підключено", "Не підключено")
            StatusLine("Доступ до сповіщень", dnd.listener, "Надано", "Немає")
            StatusLine("Не турбувати", dnd.active, "Увімкнено", "Вимкнено")
            StatusLine("Керування режимом", dnd.access, "Дозволено", "Немає доступу")
            if (!enabled || !prefs.dndMode || !dnd.active || !dnd.access || !connected) {
                Hint(when {
                    !enabled -> "Увімкніть Sonara перемикачем угорі."
                    !connected -> "Перевірте доступ Sonara до сповіщень."
                    !dnd.access -> "Дозвольте керування режимом «Не турбувати» для заміни звуків."
                    !prefs.dndMode -> "Заміну звуку вимкнено в «Основних»."
                    else -> "Android не приглушує оригінальні звуки. Заміна мелодій неактивна."
                })
                if (enabled && connected && dnd.access && prefs.dndMode && !dnd.active) {
                    OutlinedButton(onClick = {
                        runCatching { Dnd.apply(context) }.onFailure {
                            Toast.makeText(context, "Перевірте дозволи режиму «Не турбувати»", Toast.LENGTH_LONG).show()
                        }
                    }) { Text("Увімкнути «Не турбувати»") }
                } else if (enabled && !prefs.dndMode) {
                    OutlinedButton(onClick = { onOpen(Section.GENERAL) }) { Text("Відкрити основні") }
                }
            }
            if (!connected || !dnd.access) {
                OutlinedButton(onClick = { onOpen(Section.PERMS) }) { Text("Перевірити дозволи") }
            }
        }
        val groups = listOf(
            "Сповіщення" to listOfNotNull(Section.GENERAL, Section.SOUND, Section.NIGHT, Section.CALLS.takeIf { LocalAppearance.current.calls }),
            "Розумна обробка" to listOf(Section.ML, Section.STATS),
            "Система" to listOf(Section.PERMS, Section.DATA, Section.DIAGNOSTICS, Section.APPEARANCE)
        )
        var found = false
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
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Surface(shape = androidx.compose.foundation.shape.CircleShape,
                            color = MaterialTheme.colorScheme.primaryContainer) {
                            Icon(s.icon, null, Modifier.padding(10.dp), tint = MaterialTheme.colorScheme.primary)
                        }
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(s.title, fontWeight = FontWeight.SemiBold)
                            Text(
                                s.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Icon(
                            Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        if (!found) Hint("Нічого не знайдено. Спробуйте «звук», «тема» або «архів».")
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

private data class DndState(val active: Boolean, val access: Boolean, val listener: Boolean)

@Composable
private fun rememberDndState(refresh: Int): DndState {
    val context = LocalContext.current
    fun snapshot() = DndState(Dnd.isActive(context), Dnd.hasAccess(context),
        NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName))
    var state by remember(refresh) { mutableStateOf(snapshot()) }
    DisposableEffect(context, refresh) {
        val receiver = object : android.content.BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) { state = snapshot() }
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
    val prefs = LocalContext.current.getSharedPreferences("sonara_legacy", 0)
    SubTitle("Тема")
    ChoiceRow(listOf("system" to "Системна", "light" to "Світла", "dark" to "Темна"), state.theme, "theme") {
        prefs.edit().putString("theme", it).apply()
    }
    SwitchRow("Показувати вкладку «Правила»", state.rules) {
        prefs.edit().putBoolean("showRules", it).apply()
    }
    Hint("Збережені правила діють, навіть якщо вкладку приховано.")
}

// General

@Composable
private fun WorkMode() {
    val context = LocalContext.current
    val prefs = Prefs.get(context)
    val refresh = rememberResumeCount()
    var mode by remember(refresh) { mutableStateOf(Modes.notificationMode(prefs)) }
    DisposableEffect(context, refresh) {
        val store = context.getSharedPreferences("sonara_legacy", 0)
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
            mode = Modes.notificationMode(prefs)
        }
        store.registerOnSharedPreferenceChangeListener(listener)
        onDispose { store.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    SubTitle("Режим роботи")
    SettingsGroup {
        Hint("Виберіть, як Sonara повідомлятиме про дозволені сповіщення з усіх застосунків. Тихі й заблоковані залишаться без сигналу.")
        Modes.choices.chunked(2).forEach { pair ->
            ChoiceRow(pair.map { it to Modes.label(it) }, mode, "work") {
                Modes.applyManual(prefs, it)
                mode = it
                NotifierListener.instance?.updateStatusNote()
            }
        }
        Hint("Гучність регулюється на телефоні. Уночі ручний вибір діє до кінця розкладу.")
    }
}

@Composable
private fun GeneralSection(openSound: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { Prefs.get(context) }
    var dndMode by remember { mutableStateOf(prefs.dndMode) }

    SubTitle("Сповіщення")
    SettingsGroup {
        SwitchRow("Керувати звуком через Sonara", dndMode) {
            dndMode = it
            prefs.dndMode = it
            Dnd.apply(context)
        }
        Hint("Sonara вмикає «Не турбувати» й озвучує дозволені сповіщення. Без цього режиму можливий також звук самого застосунку.")
        HorizontalDivider()
        TextButton(onClick = openSound, modifier = Modifier.fillMaxWidth().testTag("open-sound")) {
            Text("Звук", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null)
        }
    }
    WorkMode()
    SubTitle("Додатково")
    SettingsGroup {
        SwitchRow("Фільтрація дзвінків", LocalAppearance.current.calls) { prefs.callsEnabled = it }
        if (LocalAppearance.current.calls) CallAccess()
        else Hint("Увімкніть, щоб налаштувати фільтр, мелодію та історію дзвінків.")
    }
}

@Composable
internal fun SettingsGroup(content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Surface(shape = MaterialTheme.shapes.medium) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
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
    var callRingName by remember { mutableStateOf(ringName(context, prefs.callRingUri, ring = true)) }
    var notifSoundName by remember { mutableStateOf(ringName(context, prefs.notifSoundUri, ring = false)) }

    val callPicker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            @Suppress("DEPRECATION")
            val uri = res.data?.getParcelableExtra<Uri>(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            prefs.callRingUri = uri?.toString().orEmpty()
            callRingName = ringName(context, prefs.callRingUri, ring = true)
        }
    }
    val notifPicker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            @Suppress("DEPRECATION")
            val uri = res.data?.getParcelableExtra<Uri>(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            prefs.notifSoundUri = uri?.toString().orEmpty()
            notifSoundName = ringName(context, prefs.notifSoundUri, ring = false)
        }
    }
    val callFilePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let {
            scope.launch {
                val dest = copySoundFile(context, it)
                if (dest != null) {
                    prefs.callRingUri = dest
                    callRingName = ringName(context, dest, ring = true)
                } else Toast.makeText(context, "Не вдалося прочитати файл", Toast.LENGTH_SHORT).show()
            }
        }
    }
    val notifFilePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let {
            scope.launch {
                val dest = copySoundFile(context, it)
                if (dest != null) {
                    prefs.notifSoundUri = dest
                    notifSoundName = ringName(context, dest, ring = false)
                } else Toast.makeText(context, "Не вдалося прочитати файл", Toast.LENGTH_SHORT).show()
            }
        }
    }

    if (LocalAppearance.current.calls) SettingsGroup {
        SwitchRow("Мелодія Sonara для вхідних дзвінків", ringInDnd) {
            ringInDnd = it; prefs.ringInDnd = it
        }
        Hint("Гучність визначає системний регулятор дзвінків.")
        SubTitle("Вхідний дзвінок")
        AlertModeChips(callAlertMode) { callAlertMode = it; prefs.callAlertMode = it }
        Hint("Мелодія · $callRingName")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = {
                callPicker.launch(ringPickerIntent(RingtoneManager.TYPE_RINGTONE, prefs.callRingUri, "Мелодія дзвінка"))
            }) { Text("Системна") }
            OutlinedButton(onClick = { callFilePicker.launch(arrayOf("audio/*")) }) { Text("Свій файл") }
            OutlinedButton(onClick = {
                prefs.callRingUri = ""; callRingName = ringName(context, "", ring = true)
            }) { Text("Вбудована") }
            OutlinedButton(onClick = {
                if (!Sounder.testCall(context)) {
                    Toast.makeText(context, "Не вдалося відтворити мелодію", Toast.LENGTH_SHORT).show()
                }
            }) { Text("Перевірити") }
        }

    }
    WorkMode()
    SubTitle("Мелодія сповіщень")
    SettingsGroup {
        Text(notifSoundName, style = MaterialTheme.typography.titleLarge)
        Hint("Цей звук діє для всіх застосунків без окремої мелодії.")
        if (prefs.notifSoundUri.isBlank()) {
            Hint("Мелодія змінюється разом із системним звуком Android.")
        } else SoundOption("Повернути системний звук", "Використовувати мелодію Android") {
            prefs.notifSoundUri = ""
            notifSoundName = ringName(context, "", false)
        }
        SoundOption("Вибрати мелодію", "Зі списку звуків телефона") {
            notifPicker.launch(ringPickerIntent(RingtoneManager.TYPE_NOTIFICATION, prefs.notifSoundUri, "Звук сповіщення"))
        }
        SoundOption("Вибрати аудіофайл", "З пам’яті телефона") {
            notifFilePicker.launch(arrayOf("audio/*"))
        }
        OutlinedButton(modifier = Modifier.fillMaxWidth(), onClick = {
            scope.launch {
                if (!withContext(Dispatchers.IO) { Sounder.testNotif(context) })
                    Toast.makeText(context, "Перевірте мелодію та гучність телефона", Toast.LENGTH_SHORT).show()
            }
        }) { Text("Прослухати мелодію") }
    }
    SubTitle("Перевірка")
    SettingsGroup {
        Hint("Перевірте мелодію й вібрацію в поточному режимі. Тест Sonara зникне за 8 секунд.")
        Button(modifier = Modifier.fillMaxWidth(), onClick = {
            scope.launch {
                runCatching { withContext(Dispatchers.IO) { Sounder.testFullNotification(context) } }
                    .onFailure { Toast.makeText(context, "Перевірте дозволи Sonara", Toast.LENGTH_SHORT).show() }
            }
        }) { Text("Тестове сповіщення") }
    }
}

@Composable
internal fun SoundOption(title: String, detail: String, enabled: Boolean = true, choose: () -> Unit) {
    Surface(onClick = choose, enabled = enabled, modifier = Modifier.padding(vertical = 3.dp), shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceVariant) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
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

    SwitchRow("Нічний режим за розкладом", nightEnabled) {
        nightEnabled = it; prefs.nightEnabled = it
        Modes.clearOverride(prefs)
        Sounder.showStatus(context)
    }
    Hint(
        "У заданий час автоматично вмикається вибраний режим. " +
                "Ручний вибір у шторці діє до кінця нічного періоду. " +
                "Далі знову діє розклад."
    )

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedButton(onClick = { pickStart = true }) { Text("З ${Modes.formatTime(nightStart)}") }
        OutlinedButton(onClick = { pickEnd = true }) { Text("До ${Modes.formatTime(nightEnd)}") }
    }

    SubTitle("Режим уночі")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(Modes.VIBRATE, Modes.SILENT).forEach { m ->
            FilterChip(selected = nightMode == m, onClick = {
                nightMode = m; prefs.nightMode = m
                Modes.clearOverride(prefs); Sounder.showStatus(context)
            }, label = { Text(modeTitle(m)) })
        }
    }

    if (LocalAppearance.current.calls) {
        SwitchRow("Уночі лише дозволені дзвінки", callsWhitelist) {
            callsWhitelist = it; prefs.nightCallsWhitelistOnly = it
        }
        Hint("Незалежно від денних налаштувань, уночі телефонувати зможуть лише номери з правилом «Пропускати».")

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
            TextButton(onClick = { onConfirm(state.hour * 60 + state.minute) }) { Text("ОК") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Скасувати") } },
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
    var encrypted by remember { mutableStateOf(prefs.dbEncrypted) }
    var appLock by remember { mutableStateOf(prefs.appLock) }
    var confirmClearAll by remember { mutableStateOf(false) }
    var confirmClearUnlabeled by remember { mutableStateOf(false) }
    var confirmEncrypt by remember { mutableStateOf<Boolean?>(null) }
    var busy by remember { mutableStateOf(false) }

    BackupPanel { autoPruneDays = prefs.autoPruneDays }

    SubTitle("Архів")
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Автоочищення непозначених записів", modifier = Modifier.weight(1f))
        Switch(checked = autoPruneDays > 0, onCheckedChange = {
            autoPruneDays = if (it) 30 else 0; prefs.autoPruneDays = autoPruneDays
        })
    }
    if (autoPruneDays > 0) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(7, 30, 90).forEach { d ->
                FilterChip(selected = autoPruneDays == d, onClick = {
                    autoPruneDays = d; prefs.autoPruneDays = d
                }, label = { Text("$d дн.") })
            }
        }
    }
    Hint("Позначені записи для навчання моделі зберігаються.")

    OutlinedButton(onClick = { confirmClearUnlabeled = true }) { Text("Очистити непозначені") }
    OutlinedButton(
        onClick = { confirmClearAll = true },
        colors = androidx.compose.material3.ButtonDefaults.outlinedButtonColors(
            contentColor = MaterialTheme.colorScheme.error
        ),
    ) { Text("Очистити весь архів") }

    SubTitle("Приватність")
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Шифрування архіву")
            Text(
                "SQLCipher, ключ в апаратному Keystore",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = encrypted, enabled = !busy, onCheckedChange = { confirmEncrypt = it })
    }
    Hint(
        "Після перезапуску телефона база недоступна до першого розблокування. " +
                "До того діє типове правило без архівації."
    )
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Вхід за біометрією або PIN")
            Text(
                "Відбиток, обличчя або код блокування",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = appLock, onCheckedChange = { want ->
            if (want) {
                val can = BiometricManager.from(context).canAuthenticate(
                    BiometricManager.Authenticators.BIOMETRIC_WEAK or
                            BiometricManager.Authenticators.DEVICE_CREDENTIAL
                ) == BiometricManager.BIOMETRIC_SUCCESS
                if (!can) {
                    Toast.makeText(context, "Налаштуйте блокування пристрою", Toast.LENGTH_LONG).show()
                    return@Switch
                }
            }
            appLock = want; prefs.appLock = want
        })
    }

    ResetPanel(enabled = !busy, onReset = onReset)

    if (confirmClearUnlabeled) ConfirmDialog(
        "Видалити всі непозначені записи?",
        "Позначені записи залишаться.",
        onDismiss = { confirmClearUnlabeled = false },
    ) {
        scope.launch { db.notifDao().clearUnlabeled() }
        confirmClearUnlabeled = false
    }
    if (confirmClearAll) ConfirmDialog(
        "Очистити весь архів?",
        "Усі записи, зокрема позначені, буде видалено. Модель збережеться до наступного навчання.",
        onDismiss = { confirmClearAll = false },
    ) {
        scope.launch { db.notifDao().clearAll() }
        confirmClearAll = false
    }
    confirmEncrypt?.let { enable ->
        ConfirmDialog(
            if (enable) "Увімкнути шифрування?" else "Вимкнути шифрування?",
            "Після перенесення даних застосунок і служба перезапустяться.",
            onDismiss = { confirmEncrypt = null },
        ) {
            confirmEncrypt = null
            busy = true
            scope.launch {
                val ok = withContext(NonCancellable + Dispatchers.IO) {
                    Db.switchEncryption(context, enable)
                }
                if (ok) {
                    Toast.makeText(context, "Готово, перезапуск…", Toast.LENGTH_SHORT).show()
                    delay(800)
                    exitProcess(0)
                } else {
                    busy = false
                    Toast.makeText(context, "Не вдалося змінити шифрування", Toast.LENGTH_LONG).show()
                }
            }
        }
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
    SubTitle("Почати спочатку")
    SettingsGroup {
        Hint("Видалити дані Sonara на цьому телефоні. За потреби спершу експортуйте резервну копію.")
        Button(enabled = enabled && !working, colors = danger, modifier = Modifier.fillMaxWidth(),
            onClick = { confirm = true }) { Text("Скинути всі дані") }
    }
    if (confirm) AlertDialog(
        onDismissRequest = { if (!working) confirm = false },
        title = { Text("Скинути Sonara?") },
        text = {
            Text(if (working) "Очищення даних…" else
                "Назавжди видалити архів, ML-мітки, модель, правила, налаштування, статистику, журнали й копії звуків Sonara?\n\n" +
                "Залишаться дозволи Android, захист входу, шифрування, зовнішні резервні копії та оригінали аудіофайлів.")
        },
        dismissButton = {
            TextButton(enabled = !working, onClick = { confirm = false }) { Text("Скасувати") }
        },
        confirmButton = {
            Button(enabled = !working, colors = danger, onClick = {
                working = true
                scope.launch {
                    val result = runCatching { com.sonara.legacy.logic.LocalReset.run(context) }
                    android.os.Handler(context.mainLooper).post {
                        working = false
                        confirm = false
                        Toast.makeText(context.applicationContext, if (result.isSuccess) "Дані Sonara скинуто" else
                            "Не вдалося завершити скидання. Частину даних могло бути видалено.", Toast.LENGTH_LONG).show()
                        if (result.isSuccess) onReset()
                    }
                }
            }) { Text("Скинути все") }
        }
    )
}

@Composable
internal fun ConfirmDialog(title: String, text: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = { Button(onClick = onConfirm) { Text("Так") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Скасувати") } },
    )
}

// Permissions

@Composable
private fun rememberResumeCount(): Int {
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
    PermissionRow("Доступ до сповіщень", state.listener, "Потрібен для архіву, розумної обробки й правил.") {
        context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
    }
    PermissionRow("Керування «Не турбувати»", state.access, "Дозволяє приглушити оригінальний сигнал і відтворити вибрану мелодію.") {
        context.startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
    }
    val post = android.Manifest.permission.POST_NOTIFICATIONS
    var allowed by remember(refresh) { mutableStateOf(androidx.core.app.NotificationManagerCompat.from(context).areNotificationsEnabled()) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it }
    PermissionRow("Сповіщення Sonara", allowed, "Показує режим роботи в шторці й дозволяє надсилати тести.") {
        if (!allowed && android.os.Build.VERSION.SDK_INT >= 33 && androidx.core.app.ActivityCompat.shouldShowRequestPermissionRationale(context as android.app.Activity, post))
            launcher.launch(post)
        else context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
    }
}

@Composable
private fun PermsSection() {
    val context = LocalContext.current
    val refresh = rememberResumeCount()
    SubTitle("Сповіщення та звук")
    NotificationPermissions(refresh = refresh)
    val batteryIgnored = remember(refresh) {
        (context.getSystemService(Context.POWER_SERVICE) as PowerManager)
            .isIgnoringBatteryOptimizations(context.packageName)
    }

    if (LocalAppearance.current.calls) CallAccess()
    SubTitle("Робота у фоні")
    PermissionRow("Батарея без обмежень", batteryIgnored, "Додатково. Допомагає, якщо телефон присипляє Sonara й сповіщення запізнюються.") {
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
private fun SubTitle(text: String) {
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
    ChoiceRow(listOf("BOTH" to "Звук і вібрація", "SOUND" to "Звук", "VIBRATE" to "Вібрація"),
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
                Text(if (granted) "Надано" else "Немає", Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    style = MaterialTheme.typography.labelMedium)
            }
        }
        if (detail.isNotEmpty()) Hint(detail)
        if (!granted || detail.isNotEmpty()) {
            androidx.compose.material3.FilledTonalButton(
                modifier = Modifier.fillMaxWidth().testTag("permission-$title"),
                onClick = {
                    runCatching(onClick).onFailure {
                        context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.parse("package:${context.packageName}")))
                    }
                }
            ) { Text(if (granted) "Відкрити налаштування" else "Надати") }
        }
    }
}

internal fun ringName(context: Context, uriStr: String, ring: Boolean): String = when {
    uriStr.isBlank() -> "Системний звук телефона"
    uriStr.startsWith("file:") -> Uri.parse(uriStr).lastPathSegment ?: "Файл"
    else -> runCatching {
        RingtoneManager.getRingtone(context, Uri.parse(uriStr))?.getTitle(context)
    }.getOrNull() ?: "Вибрана"
}

internal fun ringPickerIntent(type: Int, current: String, title: String): Intent =
    Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
        putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, type)
        putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, title)
        putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
        putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
        if (current.startsWith("content:")) {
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
private fun CallAccess() {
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
    Hint("Android дозволяє вибрати один визначник номера й захисту від спаму. Для перевірки викликів виберіть Sonara. Номери з контактів можуть оминати фільтр.")
    if (available) {
        PermissionRow("Визначник номера", held) {
            runCatching { launcher.launch(requireNotNull(manager).createRequestRoleIntent(role)) }
                .onFailure { returned = true }
        }
    }
    if (!held && (returned || !available)) {
        Hint("Доступ не надано. У стандартних застосунках знайдіть «Визначник номера та захист від спаму» й виберіть Sonara.")
        OutlinedButton(onClick = {
            runCatching { context.startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)) }
                .onFailure { Toast.makeText(context, "Відкрийте налаштування застосунків телефона", Toast.LENGTH_LONG).show() }
        }) { Text("Стандартні застосунки") }
    }
    val permission = android.Manifest.permission.READ_PHONE_STATE
    var phoneGranted by remember(refresh) { mutableStateOf(
        context.checkSelfPermission(permission) == android.content.pm.PackageManager.PERMISSION_GRANTED) }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { phoneGranted = it }
    PermissionRow("Стан телефона для мелодії Sonara",
        phoneGranted) {
        request.launch(permission)
    }
    Hint("Номери налаштовуються у вкладці «Правила». Її можна показати в розділі «Оформлення».")
}
