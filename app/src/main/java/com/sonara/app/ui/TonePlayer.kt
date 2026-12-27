package com.sonara.app.ui

import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sonara.app.AppLanguage.string as appString
import com.sonara.app.R
import android.media.AudioDeviceInfo
import android.media.RingtoneManager
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sonara.app.service.SoundLevel
import com.sonara.app.service.Sounder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.Color

private fun routeLabel(type: Int?) = when (type) {
    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
    AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER -> "Bluetooth"
    AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
    AudioDeviceInfo.TYPE_USB_HEADSET -> appString(R.string.headphones)
    AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> appString(R.string.phone)
    null -> appString(R.string.playback)
    else -> appString(R.string.external_device)
}

@Composable
internal fun TonePlayer(key: String, uri: String, compact: Boolean = false, profile: Boolean = false,
                        container: Color = Color.Transparent) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val active = Sounder.preview.collectAsStateWithLifecycle().value == key
    var loading by remember { mutableStateOf(false) }
    val refresh = if (compact) 0 else rememberResumeCount()
    val systemDefault = uri.isBlank() || uri == RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION).toString()
    val fallback = if (systemDefault) appString(R.string.phone_s_system_sound) else appString(R.string.tone)
    var title by remember(uri, profile, compact) { mutableStateOf(fallback) }
    LaunchedEffect(uri, refresh, compact, profile) {
        if (!compact) title = withContext(Dispatchers.IO) {
            if (!systemDefault) ringName(context, uri)
            else {
                val actual = try {
                    RingtoneManager.getActualDefaultRingtoneUri(context, RingtoneManager.TYPE_NOTIFICATION)
                } catch (_: SecurityException) { return@withContext fallback }
                val name = actual?.let { ringName(context, it.toString()) } ?: appString(R.string.no_sound)
                if (profile) appString(R.string.system_tone_name, name) else appString(R.string.phone_tone_name, name)
            }
        }
    }
    var route by remember(active) { mutableStateOf<Int?>(null) }
    LaunchedEffect(active) {
        while (active) {
            route = Sounder.routedOutput()
            kotlinx.coroutines.delay(250)
        }
    }
    DisposableEffect(key, uri) {
        onDispose { if (Sounder.preview.value == key) Sounder.stopPreview() }
    }
    val toggle: () -> Unit = {
        loading = true
        scope.launch {
            try {
                if (!active) SoundLevel.prepare(context, uri)
                val error = withContext(Dispatchers.IO) { Sounder.previewTone(context, key, uri) }
                if (error != null) Toast.makeText(context, error, Toast.LENGTH_LONG).show()
            } catch (e: kotlinx.coroutines.CancellationException) {
                if (Sounder.preview.value == key) Sounder.stopPreview()
                throw e
            } finally { loading = false }
        }
    }
    val icon = if (active) Icons.Outlined.Stop else Icons.Outlined.PlayArrow
    val label = if (active) appString(R.string.stop) else appString(R.string.preview_sound)
    val colors = MaterialTheme.colorScheme
    if (compact) {
        IconButton(onClick = toggle, enabled = !loading) {
            Surface(shape = CircleShape, color = colors.primaryContainer, contentColor = colors.onPrimaryContainer) {
                Icon(icon, label, Modifier.padding(5.dp).size(20.dp))
            }
        }
    } else {
        Surface(onClick = toggle, enabled = !loading, shape = MaterialTheme.shapes.medium,
            color = container, contentColor = colors.onSurface) {
            Row(Modifier.fillMaxWidth().padding(12.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Surface(shape = CircleShape, color = colors.primary, contentColor = colors.onPrimary) {
                    Icon(icon, if (profile) label else null, Modifier.padding(10.dp).size(24.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (active || !profile) Hint(if (active) "$label · ${routeLabel(route)}" else label)
                }
            }
        }
    }
}

@Composable
internal fun ToneConfirm(uri: Uri, onDismiss: () -> Unit, onChoose: () -> Unit) {
    var saving by remember(uri) { mutableStateOf(false) }
    AlertDialog(onDismissRequest = { if (!saving) onDismiss() },
        title = { Text(appString(R.string.new_sound)) },
        text = { TonePlayer("candidate", uri.toString(), container = MaterialTheme.colorScheme.surfaceVariant) },
        confirmButton = { MainButton(appString(R.string.select), enabled = !saving) {
            saving = true
            Sounder.stopPreview()
            onChoose()
        } },
        dismissButton = { PlainButton(appString(R.string.cancel), enabled = !saving, onClick = onDismiss) })
}
