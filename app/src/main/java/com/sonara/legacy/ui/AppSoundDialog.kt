package com.sonara.legacy.ui

import android.app.Activity
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.graphics.vector.ImageVector
import com.sonara.legacy.data.Action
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
import com.sonara.legacy.service.Sounder
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AppSoundDialog(
    pkg: String, label: String, initial: String, initialAction: String,
    onDismiss: () -> Unit, onSave: suspend (String, String) -> Unit,
) {
    var action by rememberSaveable { mutableStateOf(initialAction) }
    var info by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    var report by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var selected by rememberSaveable { mutableStateOf(initial) }
    var fromFile by rememberSaveable { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    DisposableEffect(Unit) { onDispose { Sounder.stopPreview() } }
    fun select(uri: Uri?, file: Boolean) {
        Sounder.stopPreview()
        selected = uri?.toString().orEmpty()
        fromFile = file
        error = null
        report = null
    }

    val system = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            @Suppress("DEPRECATION")
            val uri = result.data?.getParcelableExtra<Uri>(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            select(uri, false)
        }
    }
    val files = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) select(uri, true)
    }
    val name = remember(selected) {
        if (selected.isBlank()) ringName(context, com.sonara.legacy.data.Prefs.get(context).notifSoundUri, false)
        else ringName(context, selected, ring = false)
    }

    androidx.compose.ui.window.Dialog(
        onDismissRequest = { if (!saving) onDismiss() },
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 20.dp),
            shape = MaterialTheme.shapes.large) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AppIcon(pkg, context, 46)
                    Spacer(Modifier.width(12.dp))
                    Text(label, Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
                    IconButton(onClick = { info = !info }) { Icon(Icons.Outlined.Info, "Інформація про пакет") }
                }
                if (info) Text(pkg, style = MaterialTheme.typography.bodySmall)
                Text("Обробка сповіщень", Modifier.padding(vertical = 12.dp), style = MaterialTheme.typography.titleMedium)
                choices.forEach { option ->
                    val current = action == option.action
                    Surface(modifier = Modifier.padding(vertical = 3.dp), shape = MaterialTheme.shapes.medium, color = if (current)
                        MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant) {
                        Row(Modifier.fillMaxWidth().selectable(current,
                            interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                            indication = null, enabled = !saving, role = Role.RadioButton) {
                            action = option.action
                            report = null
                        }.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(option.icon, null, tint = actionColor(option.action))
                            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                                Text(actionName(option.action), style = MaterialTheme.typography.titleSmall)
                                Text(option.description, style = MaterialTheme.typography.bodySmall)
                            }
                            RadioButton(selected = current, onClick = null)
                        }
                    }
                }
                HorizontalDivider(Modifier.padding(vertical = 10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(name, Modifier.weight(1f), color = MaterialTheme.colorScheme.primary)
                    IconButton(enabled = !saving, onClick = {
                        error = if (Sounder.testNotif(context, selected)) null else "Не вдалося відтворити звук"
                    }) { Icon(Icons.Outlined.PlayCircle, "Слухати або зупинити") }
                }
                Hint(if (selected.isBlank()) "Використовується спільна мелодія Sonara." else "Власна мелодія для $label. Натисніть «Зберегти», щоб застосувати.")
                SoundOption("Системні мелодії", "Вибрати звук зі списку телефона", !saving) {
                    Sounder.stopPreview()
                    runCatching {
                        system.launch(ringPickerIntent(RingtoneManager.TYPE_NOTIFICATION, selected, "Звук сповіщень"))
                    }.onFailure { error = "Системний вибір недоступний" }
                }
                SoundOption("Вибрати аудіофайл", "З пам’яті телефона", !saving) {
                    Sounder.stopPreview()
                    files.launch(arrayOf("audio/*"))
                }
                if (selected.isNotBlank()) {
                    val common = ringName(context, com.sonara.legacy.data.Prefs.get(context).notifSoundUri, false)
                    SoundOption("Повернути спільну мелодію", common, !saving) { select(null, false) }
                }
                if (selected != initial) Text("Зміни ще не збережено", color = MaterialTheme.colorScheme.primary)
                Text("Звук діє для дозволених сповіщень у режимі «Не турбувати».",
                    style = MaterialTheme.typography.bodySmall)
                Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.padding(top = 12.dp)) {
                    Column(Modifier.padding(16.dp)) {
                        Text("Тестове сповіщення", style = MaterialTheme.typography.titleMedium)
                        Text("Sonara покаже тест із назвою й іконкою $label. Для блокування результат з’явиться тільки тут.", style = MaterialTheme.typography.bodySmall)
                        OutlinedButton(enabled = !saving && !testing, modifier = Modifier.fillMaxWidth(), onClick = {
                            testing = true
                            val tone = selected
                            val draft = action
                            scope.launch {
                                report = runCatching {
                                    withContext(Dispatchers.IO) { Sounder.testApp(context, pkg, label, draft, tone) }
                                }.getOrElse { "Не вдалося перевірити сповіщення" }
                                testing = false
                            }
                        }) { Text("Надіслати тест") }
                        report?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                    }
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                Row(Modifier.fillMaxWidth().padding(vertical = 18.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedButton(enabled = !saving, onClick = onDismiss, modifier = Modifier.weight(1f)) { Text("Скасувати") }
                    Button(enabled = !saving, modifier = Modifier.weight(1f), onClick = {
                        saving = true
                        scope.launch {
                            val uri = if (fromFile) copySoundFile(context, Uri.parse(selected), appPackage = pkg) else selected
                            if (uri != null) {
                                try {
                                    onSave(uri, action)
                                } catch (_: Exception) {
                                    saving = false
                                    error = "Не вдалося зберегти правило"
                                    return@launch
                                }
                                val previous = Uri.parse(initial)
                                if (initial != uri && previous.scheme == "file") {
                                    val folder = java.io.File(context.filesDir, "app-sounds/$pkg")
                                    val old = java.io.File(previous.path.orEmpty())
                                    if (old.parentFile == folder) old.delete()
                                }
                            } else {
                                saving = false
                                error = "Не вдалося скопіювати файл"
                            }
                        }
                    }) { Text("Зберегти") }
                }
            }
        }
    }
}

private data class Choice(val action: String, val icon: ImageVector, val description: String)

private val choices = listOf(
    Choice(Action.ML, Icons.Outlined.AutoAwesome, "Типово · Sonara вчиться на ваших мітках"),
    Choice(Action.ALLOW, Icons.Outlined.NotificationsActive, "Завжди дозволяти без рішення ML"),
    Choice(Action.SILENCE, Icons.Outlined.NotificationsOff, "Показувати без звуку"),
    Choice(Action.BLOCK, Icons.Outlined.Block, "Прибирати сповіщення"),
)
