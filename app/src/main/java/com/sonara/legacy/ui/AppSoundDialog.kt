package com.sonara.legacy.ui

import android.app.Activity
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
internal fun AppSoundDialog(pkg: String, label: String, initial: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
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
        if (selected.isBlank()) "Загальний звук Sonara"
        else ringName(context, selected, ring = false)
    }

    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true,
        confirmValueChange = { !saving || it != SheetValue.Hidden })
    ModalBottomSheet(onDismissRequest = { if (!saving) onDismiss() }, sheetState = sheet) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 22.dp)) {
            Text(label, style = MaterialTheme.typography.headlineSmall)
            Text(name, Modifier.padding(vertical = 12.dp), color = MaterialTheme.colorScheme.primary)
            TextButton(enabled = !saving, onClick = {
                Sounder.stopPreview()
                runCatching {
                    system.launch(ringPickerIntent(RingtoneManager.TYPE_NOTIFICATION, selected, "Звук сповіщень"))
                }.onFailure { error = "Системний вибір недоступний" }
            }) { Text("Системні мелодії") }
            TextButton(enabled = !saving, onClick = {
                Sounder.stopPreview()
                files.launch(arrayOf("audio/*"))
            }) { Text("Вибрати аудіофайл") }
            TextButton(enabled = !saving, onClick = {
                error = if (Sounder.testNotif(context, selected)) null else "Не вдалося відтворити звук"
            }) { Text("Слухати або зупинити") }
            TextButton(enabled = !saving, onClick = { select(null, false) }) { Text("Повернути загальний звук") }
            Text("Звук діє для дозволених сповіщень у режимі «Не турбувати».",
                style = MaterialTheme.typography.bodySmall)
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Row(Modifier.fillMaxWidth().padding(vertical = 18.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(enabled = !saving, onClick = onDismiss, modifier = Modifier.weight(1f)) { Text("Скасувати") }
                Button(enabled = !saving, modifier = Modifier.weight(1f), onClick = {
                    saving = true
                    scope.launch {
                        val uri = if (fromFile) copySoundFile(context, Uri.parse(selected), appPackage = pkg) else selected
                        if (uri != null) {
                            onSave(uri)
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
