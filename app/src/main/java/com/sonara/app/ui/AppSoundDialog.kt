package com.sonara.app.ui

import com.sonara.app.AppLanguage.string as appString
import com.sonara.app.R
import android.app.Activity
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.graphics.vector.ImageVector
import com.sonara.app.data.Action
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import android.media.RingtoneManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import com.sonara.app.service.Sounder
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AppSoundDialog(
    pkg: String, label: String, initial: String, initialAction: String,
    onDismiss: () -> Unit, onSave: suspend (String, String?) -> Unit,
) {
    val context = LocalContext.current
    val busy = remember { mutableStateOf(false) }
    androidx.compose.ui.window.Dialog(onDismissRequest = { if (!busy.value) onDismiss() }) {
        AnimatedDialogSurface {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AppIcon(pkg, context, 32)
                    Spacer(Modifier.width(8.dp))
                    Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, maxLines = 2)
                    FilledTonalIconButton(enabled = !busy.value, onClick = onDismiss) { Icon(Icons.Outlined.Close, appString(R.string.close)) }
                }
                AppSoundSettings(pkg, label, initial, initialAction, busy, showMute = true, onSave = onSave)
            }
        }
    }
}

@Composable
internal fun AppSoundSettings(
    pkg: String, label: String, initial: String, initialAction: String,
    busy: MutableState<Boolean>, showMute: Boolean, onSave: suspend (String, String?) -> Unit,
) {
    var action by rememberSaveable { mutableStateOf(initialAction) }
    var candidate by remember { mutableStateOf<Pair<Uri, Boolean>?>(null) }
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

    val system = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            @Suppress("DEPRECATION")
            val uri = result.data?.getParcelableExtra<Uri>(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            if (uri != null) candidate = uri to false
        }
    }
    val files = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) candidate = uri to true
    }
    val prefs = com.sonara.app.data.Prefs.get(context)
    candidate?.let { (uri, file) ->
        ToneConfirm(uri, { candidate = null }) {
            candidate = null
            val useDefault = !file && RingtoneManager.isDefault(uri) && prefs.notifSoundUri.isBlank()
            save(if (useDefault) "" else uri.toString(), action, file)
        }
    }
    choices.chunked(2).forEach { pair ->
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            pair.forEach { option ->
                val current = action == option.action
                val color = actionColor(option.action)
                Surface(selected = current, enabled = !saving, onClick = {
                    if (!current) save(selected, option.action)
                }, modifier = Modifier.weight(1f).testTag("app-action-${option.action}"), shape = MaterialTheme.shapes.medium,
                    color = color.copy(alpha = if (current) .18f else .06f),
                    border = if (current) androidx.compose.foundation.BorderStroke(1.dp, color) else null) {
                    Row(Modifier.heightIn(min = 42.dp).padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Icon(if (current) Icons.Outlined.Check else option.icon, null, Modifier.size(18.dp), tint = color)
                        Spacer(Modifier.width(6.dp))
                        Text(actionName(option.action), style = MaterialTheme.typography.labelLarge, color = color)
                    }
                }
            }
        }
    }
    if (action == Action.ALLOW || action == Action.ML) {
        if (!showMute) NotificationSectionTitle(appString(R.string.tone))
        TonePlayer("profile-$pkg", selected.ifBlank { prefs.notifSoundUri }, profile = true)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilledTonalButton(modifier = Modifier.weight(1f), enabled = !saving, contentPadding = PaddingValues(6.dp), onClick = {
                Sounder.stopPreview()
                runCatching {
                    system.launch(ringPickerIntent(RingtoneManager.TYPE_NOTIFICATION, selected.ifBlank { prefs.notifSoundUri }, appString(R.string.notification_sound)))
                }.onFailure { error = appString(R.string.system_picker_unavailable) }
            }) { Text(appString(R.string.system_sounds), textAlign = TextAlign.Center) }
            FilledTonalButton(modifier = Modifier.weight(1f), enabled = !saving, contentPadding = PaddingValues(6.dp), onClick = {
                Sounder.stopPreview()
                files.launch(arrayOf("audio/*"))
            }) { Text(appString(R.string.audio_from_phone), textAlign = TextAlign.Center) }
        }
    }
    if (showMute) MuteControl(pkg, canStart = action != Action.BLOCK)
    if (prefs.testNotifications) Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.primaryContainer,
        modifier = Modifier.padding(top = 12.dp)) {
        Column(Modifier.padding(16.dp)) {
            OutlinedButton(enabled = !saving && !testing, modifier = Modifier.fillMaxWidth(), onClick = {
                testing = true
                val tone = selected
                val draft = action
                scope.launch {
                    report = runCatching {
                        withContext(Dispatchers.IO) { Sounder.testApp(context, pkg, label, draft, tone) }
                    }.getOrElse { appString(R.string.couldn_t_test_notification) }
                    testing = false
                }
            }) { Text(appString(R.string.send_test)) }
            report?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
    }
    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
}

private data class Choice(val action: String, val icon: ImageVector)

private val choices = listOf(
    Choice(Action.ML, Icons.Outlined.AutoAwesome),
    Choice(Action.ALLOW, Icons.Outlined.NotificationsActive),
    Choice(Action.SILENCE, Icons.Outlined.NotificationsOff),
    Choice(Action.BLOCK, Icons.Outlined.Block),
)

@Composable
internal fun MuteControl(pkg: String, canStart: Boolean) {
    val prefs = com.sonara.app.data.Prefs.get(LocalContext.current)
    var until by remember(pkg) { mutableStateOf(prefs.mutedUntil(pkg)) }
    var expanded by remember { mutableStateOf(false) }
    LaunchedEffect(until) {
        if (until > 0) {
            kotlinx.coroutines.delay((until - System.currentTimeMillis()).coerceAtLeast(0))
            until = 0
        }
    }
    val active = until > 0
    if (!active && !canStart) return
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Surface(
            shape = MaterialTheme.shapes.medium,
            color = if (active) colors.primaryContainer else colors.surfaceVariant,
            onClick = {
                if (active) {
                    prefs.muteUntil(pkg, 0)
                    until = 0
                } else expanded = !expanded
            },
        ) {
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Outlined.NotificationsPaused, null, Modifier.size(20.dp))
                if (active) {
                    val time = java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(java.util.Date(until))
                    Text(appString(R.string.muted_until, time), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                    Text(appString(R.string.cancel), style = MaterialTheme.typography.labelLarge, color = colors.primary)
                } else {
                    Text(appString(R.string.mute_temporarily), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                    Icon(if (expanded) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown, null)
                }
            }
        }
        androidx.compose.animation.AnimatedVisibility(expanded) {
            Column {
                com.sonara.app.logic.MutePeriod.entries.chunked(2).forEach { pair ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        pair.forEach { period ->
                            FilledTonalButton(modifier = Modifier.weight(1f), contentPadding = PaddingValues(6.dp),
                                onClick = {
                                    until = period.until(java.time.ZonedDateTime.now())
                                    prefs.muteUntil(pkg, until)
                                    expanded = false
                                }) { Text(period.title) }
                        }
                    }
                }
            }
        }
    }
}
