package com.sonara.app.ui

import com.sonara.app.AppLanguage.string as appString
import com.sonara.app.R
import android.app.Activity
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.ui.Alignment
import com.sonara.app.data.Action
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import android.media.RingtoneManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.ui.unit.dp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import com.sonara.app.service.SoundLevel
import com.sonara.app.service.Sounder
import kotlinx.coroutines.launch
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.foundation.selection.selectableGroup

@Composable
internal fun AppSoundDialog(
    pkg: String, label: String, initial: String, initialAction: String,
    onDismiss: () -> Unit, detail: String = "", onSave: suspend (String, String?) -> Unit,
) {
    val context = LocalContext.current
    val busy = remember { mutableStateOf(false) }
    Sheet(label, onDismiss = { if (!busy.value) onDismiss() }, detail = detail,
        leading = { AppIcon(pkg, context, 44) }) {
        AppSoundSettings(pkg, label, initial, initialAction, busy, onSave)
    }
}

@Composable
internal fun AppSoundSettings(
    pkg: String, label: String, initial: String, initialAction: String,
    busy: MutableState<Boolean>, onSave: suspend (String, String?) -> Unit,
) {
    var action by rememberSaveable { mutableStateOf(initialAction) }
    var candidate by remember { mutableStateOf<Uri?>(null) }
    var testing by remember { mutableStateOf(false) }
    var report by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var selected by rememberSaveable { mutableStateOf(initial) }
    var saving by busy
    var error by remember { mutableStateOf<String?>(null) }

    DisposableEffect(Unit) { onDispose { Sounder.stopPreview() } }
    fun save(uri: String, next: String, file: Boolean = false) {
        if (saving) return
        Sounder.stopPreview()
        saving = true
        error = null
        report = null
        scope.launch {
            try {
                val stored = if (file) copySoundFile(context, Uri.parse(uri), appPackage = pkg) else uri
                if (stored == null) {
                    error = appString(R.string.couldn_t_copy_the_file)
                    return@launch
                }
                onSave(stored, next.takeIf { it != action })
                SoundLevel.refresh(context)
                val previous = Uri.parse(selected)
                if (stored != selected && previous.scheme == "file") {
                    val old = java.io.File(previous.path.orEmpty())
                    if (old.parentFile == java.io.File(context.filesDir, "app-sounds/$pkg")) old.delete()
                }
                selected = stored
                action = next
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                error = appString(R.string.couldn_t_save_the_rule)
            } finally { saving = false }
        }
    }

    val prefs = com.sonara.app.data.Prefs.get(context)
    val system = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            @Suppress("DEPRECATION")
            val uri = result.data?.getParcelableExtra<Uri>(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            if (uri != null) {
                val useDefault = RingtoneManager.isDefault(uri) && prefs.notifSoundUri.isBlank()
                save(if (useDefault) "" else uri.toString(), action)
            }
        }
    }
    val files = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        candidate = uri
    }
    candidate?.let { uri ->
        ToneConfirm(uri, { candidate = null }) {
            candidate = null
            save(uri.toString(), action, file = true)
        }
    }
    SubTitle(appString(R.string.for_all_notifications))
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).selectableGroup(), Arrangement.spacedBy(8.dp)) {
        listOf(Action.ML, Action.ALLOW, Action.SILENCE, Action.BLOCK).forEach { option ->
            ActionTile(option, action == option, Modifier.weight(1f).testTag("app-action-$option"), enabled = !saving) {
                if (action != option) save(selected, option)
            }
        }
    }
    if (action == Action.ALLOW || action == Action.ML) {
        SubTitle(appString(R.string.tone))
        TonePlayer("profile-$pkg", selected.ifBlank { prefs.notifSoundUri }, profile = true,
            container = MaterialTheme.colorScheme.surfaceVariant)
        ButtonRow {
            SoftButton(appString(R.string.system_sounds), Modifier.weight(1f), Icons.Outlined.MusicNote, enabled = !saving) {
                Sounder.stopPreview()
                runCatching {
                    system.launch(ringPickerIntent(RingtoneManager.TYPE_NOTIFICATION, selected.ifBlank { prefs.notifSoundUri }, appString(R.string.notification_sound)))
                }.onFailure { error = appString(R.string.system_picker_unavailable) }
            }
            SoftButton(appString(R.string.audio_from_phone), Modifier.weight(1f), Icons.Outlined.Description, enabled = !saving) {
                Sounder.stopPreview()
                files.launch(arrayOf("audio/*"))
            }
        }
    }
    MuteControl(pkg, canStart = action != Action.BLOCK)
    if (prefs.testNotifications) {
        PlainButton(appString(R.string.send_test), Modifier.fillMaxWidth().padding(top = 8.dp),
            Icons.AutoMirrored.Outlined.Send, enabled = !saving && !testing) {
            testing = true
            val tone = selected
            val draft = action
            scope.launch {
                report = runCatching {
                    withContext(Dispatchers.IO) { Sounder.testApp(context, pkg, label, draft, tone) }
                }.getOrElse { appString(R.string.couldn_t_test_notification) }
                testing = false
            }
        }
        report?.let { Hint(it) }
    }
    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
}

@Composable
internal fun MuteControl(pkg: String, canStart: Boolean) {
    val prefs = com.sonara.app.data.Prefs.get(LocalContext.current)
    var until by remember(pkg) { mutableStateOf(prefs.mutedUntil(pkg)) }
    val resumed = rememberResumeCount()
    LaunchedEffect(until, resumed) { // The delay stops while the phone sleeps
        if (until > 0) {
            kotlinx.coroutines.delay((until - System.currentTimeMillis()).coerceAtLeast(0))
            until = 0
        }
    }
    val active = until > 0
    if (!active && !canStart) return
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (active) {
            val time = java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(java.util.Date(until))
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = colors.primaryContainer,
                onClick = {
                    prefs.muteUntil(pkg, 0)
                    until = 0
                },
            ) {
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Outlined.NotificationsPaused, null, Modifier.size(20.dp))
                    Text(appString(R.string.muted_until, time), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                    Text(appString(R.string.cancel), style = MaterialTheme.typography.labelLarge, color = colors.primary)
                }
            }
        } else {
            SubTitle(appString(R.string.mute_temporarily))
            com.sonara.app.logic.MutePeriod.entries.chunked(2).forEach { pair ->
                ButtonRow {
                    pair.forEach { period ->
                        PlainButton(period.title, Modifier.weight(1f)) {
                            until = period.until(java.time.ZonedDateTime.now())
                            prefs.muteUntil(pkg, until)
                        }
                    }
                }
            }
        }
    }
}
