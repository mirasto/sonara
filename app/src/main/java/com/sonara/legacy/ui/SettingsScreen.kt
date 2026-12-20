package com.sonara.legacy.ui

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
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import com.sonara.legacy.logic.DataIO
import com.sonara.legacy.logic.Modes
import com.sonara.legacy.ml.Ml
import com.sonara.legacy.service.Dnd
import com.sonara.legacy.service.NotifierListener
import com.sonara.legacy.service.Sounder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.system.exitProcess

// Settings categories and detail screens

private enum class Section(val title: String, val subtitle: String, val icon: ImageVector) {
    GENERAL("General", "Do Not Disturb, default action and quick mode", Icons.Outlined.Tune),
    SOUND("Sound and vibration", "Sounds, volume and playback", Icons.Outlined.NotificationsActive),
    NIGHT("Night mode", "Scheduled quiet hours", Icons.Outlined.DarkMode),
    ML("Machine learning", "Classifier and training", Icons.Outlined.Psychology),
    DATA("Data and privacy", "Archive, backups, encryption and app lock", Icons.Outlined.Storage),
    PERMS("Permissions", "Required permissions", Icons.Outlined.Security),
}

@Composable
fun SettingsScreen(modifier: Modifier = Modifier) {
    var sectionName by rememberSaveable { mutableStateOf<String?>(null) }
    val section = sectionName?.let { runCatching { Section.valueOf(it) }.getOrNull() }
    BackHandler(enabled = section != null) { sectionName = null }

    if (section == null) {
        SettingsRoot(modifier) { sectionName = it.name }
    } else {
        Column(modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().padding(top = 8.dp, start = 4.dp, end = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { sectionName = null }) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                }
                Text(section.title, style = MaterialTheme.typography.titleLarge)
            }
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                when (section) {
                    Section.GENERAL -> GeneralSection()
                    Section.SOUND -> SoundSection()
                    Section.NIGHT -> NightSection()
                    Section.ML -> MlSection()
                    Section.DATA -> DataSection()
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
        Text(
            "Settings",
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.padding(top = 14.dp),
        )
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Sonara", fontWeight = FontWeight.SemiBold)
                    Text(
                        if (enabled) "Filtering is on" else "Filtering is off",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Switch(checked = enabled, onCheckedChange = {
                    enabled = it; prefs.enabled = it
                    Dnd.apply(context)
                    NotifierListener.instance?.updateStatusNote()
                })
            }
        }
        Section.entries.forEach { s ->
            Card(
                onClick = { onOpen(s) },
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                ),
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(s.icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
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
        Spacer(Modifier.padding(bottom = 12.dp))
    }
}

// General

@Composable
private fun GeneralSection() {
    val context = LocalContext.current
    val prefs = remember { Prefs.get(context) }
    var dndMode by remember { mutableStateOf(prefs.dndMode) }
    var defaultAction by remember { mutableStateOf(prefs.defaultAction) }
    var quickMode by remember { mutableStateOf(prefs.quickMode) }

    SwitchRow("Do Not Disturb", dndMode) {
        dndMode = it; prefs.dndMode = it; Dnd.apply(context)
    }
    Hint(
        "Enable Do Not Disturb to silence other apps while keeping notifications visible. " +
                "Alarms remain audible. Sonara plays allowed notifications."
    )

    SubTitle("Default action")
    Hint("Used when no rule matches and ML is unsure.")
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(Action.ALLOW, Action.SILENCE, Action.BLOCK).forEach { a ->
            FilterChip(selected = defaultAction == a, onClick = {
                defaultAction = a; prefs.defaultAction = a
            }, label = { Text(actionName(a)) })
        }
    }

    SubTitle("Quick mode")
    Hint("Also available in the ongoing notification.")
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(Modes.NORMAL, Modes.VIBRATE, Modes.SILENT).forEach { m ->
            FilterChip(selected = quickMode == m, onClick = {
                quickMode = m
                Modes.applyManual(prefs, m)
                Sounder.showStatus(context)
            }, label = { Text(Modes.label(m)) })
        }
    }
    Hint(
        "Normal uses your settings. Vibrate silences sounds for calls and notifications. " +
                "Silent disables sound for notifications and calls." +
                "Manual selections last until the end of quiet hours."
    )
}

// Sound and vibration

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SoundSection() {
    val context = LocalContext.current
    val prefs = remember { Prefs.get(context) }
    val scope = rememberCoroutineScope()
    var ringInDnd by remember { mutableStateOf(prefs.ringInDnd) }
    var soundMode by remember { mutableStateOf(prefs.soundMode) }
    var callAlertMode by remember { mutableStateOf(prefs.callAlertMode) }
    var notifAlertMode by remember { mutableStateOf(prefs.notifAlertMode) }
    var callVolume by remember { mutableFloatStateOf(prefs.callVolume) }
    var notifVolume by remember { mutableFloatStateOf(prefs.notifVolume) }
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
                } else Toast.makeText(context, "Could not read file", Toast.LENGTH_SHORT).show()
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
                } else Toast.makeText(context, "Could not read file", Toast.LENGTH_SHORT).show()
            }
        }
    }

    SwitchRow("Use Sonara ringtone for incoming calls", ringInDnd) {
        ringInDnd = it; prefs.ringInDnd = it
    }
    Hint(
        "MIUI silences the system ringtone in Do Not Disturb even for " +
                "Sonara uses the alarm stream instead."
    )

    SubTitle("Incoming call")
    AlertModeChips(callAlertMode) { callAlertMode = it; prefs.callAlertMode = it }
    Hint("Ringtone: $callRingName")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = {
            callPicker.launch(ringPickerIntent(RingtoneManager.TYPE_RINGTONE, prefs.callRingUri, "Ringtone"))
        }) { Text("System") }
        OutlinedButton(onClick = { callFilePicker.launch(arrayOf("audio/*")) }) { Text("Custom file") }
        OutlinedButton(onClick = {
            prefs.callRingUri = ""; callRingName = ringName(context, "", ring = true)
        }) { Text("System") }
        OutlinedButton(onClick = {
            if (!Sounder.testCall(context)) {
                Toast.makeText(context, "Could not play ringtone", Toast.LENGTH_SHORT).show()
            }
        }) { Text("Test") }
    }
    Text("Call volume: ${(callVolume * 100).toInt()}%")
    Slider(
        value = callVolume,
        onValueChange = { callVolume = it },
        onValueChangeFinished = { prefs.callVolume = callVolume },
        valueRange = 0.1f..1f,
    )

    SubTitle("Allowed notifications")
    AlertModeChips(notifAlertMode) { notifAlertMode = it; prefs.notifAlertMode = it }
    Hint("Sound: $notifSoundName")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = {
            notifPicker.launch(ringPickerIntent(RingtoneManager.TYPE_NOTIFICATION, prefs.notifSoundUri, "Notification sound"))
        }) { Text("System") }
        OutlinedButton(onClick = { notifFilePicker.launch(arrayOf("audio/*")) }) { Text("Custom file") }
        OutlinedButton(onClick = {
            prefs.notifSoundUri = ""; notifSoundName = ringName(context, "", ring = false)
        }) { Text("System") }
        OutlinedButton(onClick = {
            if (!Sounder.testNotif(context)) {
                Toast.makeText(context, "Could not play sound", Toast.LENGTH_SHORT).show()
            }
        }) { Text("Test") }
    }
    Text("Notification volume: ${(notifVolume * 100).toInt()}%")
    Slider(
        value = notifVolume,
        onValueChange = { notifVolume = it },
        onValueChangeFinished = { prefs.notifVolume = notifVolume },
        valueRange = 0.1f..1f,
    )

    SubTitle("Notification playback")
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FilterChip(selected = soundMode == "SOUND", onClick = {
            soundMode = "SOUND"; prefs.soundMode = "SOUND"
        }, label = { Text("Direct playback") })
        FilterChip(selected = soundMode == "MIRROR", onClick = {
            soundMode = "MIRROR"; prefs.soundMode = "MIRROR"; Sounder.recreateChannel(context)
        }, label = { Text("Mirrored notification") })
    }
    OutlinedButton(onClick = { Sounder.testFullNotification(context) }) {
        Text("Test notification")
    }
    Hint(
        "Playback uses your phone's alarm volume." +
                "MIUI theme sounds may be unavailable. Choose a local file instead."
    )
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

    SwitchRow("Night schedule", nightEnabled) {
        nightEnabled = it; prefs.nightEnabled = it
        Modes.clearOverride(prefs)
        Sounder.showStatus(context)
    }
    Hint(
        "Use the selected quiet mode during these hours." +
                "Quick controls remain available. Your selection lasts " +
                "until the night interval ends. Then the schedule resumes."
    )

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedButton(onClick = { pickStart = true }) { Text("From ${Modes.formatTime(nightStart)}") }
        OutlinedButton(onClick = { pickEnd = true }) { Text("Until ${Modes.formatTime(nightEnd)}") }
    }

    SubTitle("Night alert mode")
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(Modes.VIBRATE, Modes.SILENT).forEach { m ->
            FilterChip(selected = nightMode == m, onClick = {
                nightMode = m; prefs.nightMode = m
                Modes.clearOverride(prefs); Sounder.showStatus(context)
            }, label = { Text(Modes.label(m)) })
        }
    }

    SwitchRow("Only allow listed callers at night", callsWhitelist) {
        callsWhitelist = it; prefs.nightCallsWhitelistOnly = it
    }
    Hint("Only listed callers can get through at night regardless of daytime settings.")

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
            TextButton(onClick = { onConfirm(state.hour * 60 + state.minute) }) { Text("OK") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
        text = { TimePicker(state = state) },
    )
}

// Machine learning

@Composable
private fun MlSection() {
    val context = LocalContext.current
    val prefs = remember { Prefs.get(context) }
    val db = remember { Db.get(context) }
    val scope = rememberCoroutineScope()
    var mlEnabled by remember { mutableStateOf(prefs.mlEnabled) }
    var mlThreshold by remember { mutableFloatStateOf(prefs.mlThreshold) }
    var mlStats by remember { mutableStateOf(Ml.stats()) }
    var training by remember { mutableStateOf(false) }
    val labeledCount by db.notifDao().labeledCount().collectAsState(initial = 0)

    SwitchRow("Use ML for apps without rules", mlEnabled) {
        mlEnabled = it; prefs.mlEnabled = it
    }
    Hint(
        "Naive Bayes learns from labels in the archive using app and message features. " +
                "You can assign different modes to individual apps " +
                "on the Apps tab."
    )
    Text("Confidence threshold: ${(mlThreshold * 100).toInt()}%")
    Slider(
        value = mlThreshold,
        onValueChange = { mlThreshold = it },
        onValueChangeFinished = { prefs.mlThreshold = mlThreshold },
        valueRange = 0.5f..0.99f,
    )
    Text("Labeled entries: $labeledCount", style = MaterialTheme.typography.bodySmall)
    Text("Model: $mlStats", style = MaterialTheme.typography.bodySmall)
    OutlinedButton(
        enabled = !training,
        onClick = {
            scope.launch {
                training = true
                Toast.makeText(context, "Training started…", Toast.LENGTH_SHORT).show()
                val n = withContext(NonCancellable + Dispatchers.IO) { Ml.rebuild(db) }
                mlStats = Ml.stats()
                training = false
                Toast.makeText(
                    context,
                    if (n > 0) "Trained on $n labeled entries"
                    else "Label notifications in the archive before training.",
                    Toast.LENGTH_LONG,
                ).show()
            }
        },
    ) { Text(if (training) "Training…" else "Retrain model") }
}

// Data and privacy

@Composable
private fun DataSection() {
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

    val dateSuffix = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) }
    val backupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        uri?.let {
            scope.launch {
                val ok = DataIO.exportFullBackup(context, it)
                Toast.makeText(context, if (ok) "Backup saved" else "Backup failed", Toast.LENGTH_SHORT).show()
            }
        }
    }
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        uri?.let {
            scope.launch {
                val ok = DataIO.exportRulesAndDataset(context, it)
                Toast.makeText(context, if (ok) "Export complete" else "Export failed", Toast.LENGTH_SHORT).show()
            }
        }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let {
            scope.launch {
                val res = withContext(NonCancellable) { DataIO.importAll(context, it) }
                Toast.makeText(
                    context,
                    if (res != null) "Imported ${res.rules} rules and ${res.records} entries"
                    else "Unknown file format",
                    Toast.LENGTH_LONG,
                ).show()
                NotifierListener.requestSweep()
            }
        }
    }

    SubTitle("Archive")
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Auto-delete unlabeled entries", modifier = Modifier.weight(1f))
        Switch(checked = autoPruneDays > 0, onCheckedChange = {
            autoPruneDays = if (it) 30 else 0; prefs.autoPruneDays = autoPruneDays
        })
    }
    if (autoPruneDays > 0) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(7, 30, 90).forEach { d ->
                FilterChip(selected = autoPruneDays == d, onClick = {
                    autoPruneDays = d; prefs.autoPruneDays = d
                }, label = { Text("$d days") })
            }
        }
    }
    Hint("Labeled examples are never removed automatically.")

    OutlinedButton(onClick = { backupLauncher.launch("sonara_legacy-backup-$dateSuffix.json") }) {
        Text("Back up the entire archive as JSON")
    }
    OutlinedButton(onClick = { exportLauncher.launch("sonara_legacy-rules-$dateSuffix.json") }) {
        Text("Export rules and training examples")
    }
    OutlinedButton(onClick = { importLauncher.launch(arrayOf("application/json")) }) {
        Text("Import from file")
    }
    OutlinedButton(onClick = { confirmClearUnlabeled = true }) { Text("Clear unlabeled entries") }
    OutlinedButton(
        onClick = { confirmClearAll = true },
        colors = androidx.compose.material3.ButtonDefaults.outlinedButtonColors(
            contentColor = MaterialTheme.colorScheme.error
        ),
    ) { Text("Clear archive") }

    SubTitle("Privacy")
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Archive encryption")
            Text(
                "SQLCipher with a key in Android Keystore",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = encrypted, enabled = !busy, onCheckedChange = { confirmEncrypt = it })
    }
    Hint(
        "After restarting, unlock the phone to make the encrypted database available. " +
                "Until then the default action applies."
    )
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Biometrics or PIN")
            Text(
                "Fingerprint, face or device PIN",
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
                    Toast.makeText(context, "Device lock is not configured", Toast.LENGTH_LONG).show()
                    return@Switch
                }
            }
            appLock = want; prefs.appLock = want
        })
    }

    if (confirmClearUnlabeled) ConfirmDialog(
        "Delete all unlabeled entries?",
        "Labeled examples will be kept.",
        onDismiss = { confirmClearUnlabeled = false },
    ) {
        scope.launch { db.notifDao().clearUnlabeled() }
        confirmClearUnlabeled = false
    }
    if (confirmClearAll) ConfirmDialog(
        "Clear entire archive?",
        "All entries, including labeled ones, will be removed and the model reset.",
        onDismiss = { confirmClearAll = false },
    ) {
        scope.launch { db.notifDao().clearAll() }
        confirmClearAll = false
    }
    confirmEncrypt?.let { enable ->
        ConfirmDialog(
            if (enable) "Enable encryption?" else "Disable encryption?",
            "Data will be migrated and the app restarted.",
            onDismiss = { confirmEncrypt = null },
        ) {
            confirmEncrypt = null
            busy = true
            scope.launch {
                val ok = withContext(NonCancellable + Dispatchers.IO) {
                    Db.switchEncryption(context, enable)
                }
                if (ok) {
                    Toast.makeText(context, "Done, restarting…", Toast.LENGTH_SHORT).show()
                    delay(800)
                    exitProcess(0)
                } else {
                    busy = false
                    Toast.makeText(context, "Could not change encryption", Toast.LENGTH_LONG).show()
                }
            }
        }
    }
}

@Composable
private fun ConfirmDialog(title: String, text: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = { Button(onClick = onConfirm) { Text("Yes") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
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
internal fun NotificationPermissions(onlyMissing: Boolean = false, refresh: Int = rememberResumeCount()) {
    val context = LocalContext.current
    val nlsGranted = remember(refresh) {
        NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)
    }
    val dndGranted = remember(refresh) { Dnd.hasAccess(context) }
    val label = context.applicationInfo.loadLabel(context.packageManager)
    if (!onlyMissing || !nlsGranted) {
        PermissionRow(if (onlyMissing) "Allow $label to read notifications" else "Notification access", nlsGranted) {
            context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
    }
    if (!onlyMissing || !dndGranted) {
        PermissionRow(if (onlyMissing) "Allow $label to control Do Not Disturb to replace sounds" else "Do Not Disturb access", dndGranted) {
            context.startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
        }
    }
}

@Composable
private fun PermsSection() {
    val context = LocalContext.current
    val refresh = rememberResumeCount()
    NotificationPermissions(refresh = refresh)
    val roleManager = context.getSystemService(Context.ROLE_SERVICE) as RoleManager
    val callRoleHeld = remember(refresh) { roleManager.isRoleHeld(RoleManager.ROLE_CALL_SCREENING) }
    val batteryIgnored = remember(refresh) {
        (context.getSystemService(Context.POWER_SERVICE) as PowerManager)
            .isIgnoringBatteryOptimizations(context.packageName)
    }

    PermissionRow("Call screening role", callRoleHeld) {
        context.startActivity(roleManager.createRequestRoleIntent(RoleManager.ROLE_CALL_SCREENING))
    }
    PermissionRow("Unrestricted battery use", batteryIgnored) {
        context.startActivity(
            Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}"))
        )
    }
    HorizontalDivider(Modifier.padding(vertical = 4.dp))
    Hint(
        "On MIUI, also enable autostart for Sonara in app settings. " +
                "Otherwise the system may stop the service."
    )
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
private fun Hint(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun SwitchRow(title: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun AlertModeChips(mode: String, onChange: (String) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf("BOTH" to "Sound and vibration", "SOUND" to "Sound", "VIBRATE" to "Vibration").forEach { (v, label) ->
            FilterChip(selected = mode == v, onClick = { onChange(v) }, label = { Text(label) })
        }
    }
}

@Composable
private fun PermissionRow(title: String, granted: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title)
            Text(
                if (granted) "granted" else "not granted",
                style = MaterialTheme.typography.labelSmall,
                color = if (granted) Color(0xFF2E7D32) else MaterialTheme.colorScheme.error,
            )
        }
        if (!granted) Button(onClick = onClick) { Text("Grant") }
    }
}

internal fun ringName(context: Context, uriStr: String, ring: Boolean): String = when {
    uriStr.isBlank() -> "Android"
    uriStr.startsWith("file:") -> Uri.parse(uriStr).lastPathSegment ?: "File"
    else -> runCatching {
        RingtoneManager.getRingtone(context, Uri.parse(uriStr))?.getTitle(context)
    }.getOrNull() ?: "Selected"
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
