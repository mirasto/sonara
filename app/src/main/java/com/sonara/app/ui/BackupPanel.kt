package com.sonara.app.ui

import com.sonara.app.AppLanguage.string as appString
import com.sonara.app.R
import android.net.Uri
import android.provider.DocumentsContract
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.sonara.app.logic.BackupCrypto
import com.sonara.app.logic.DataIO
import com.sonara.app.service.Dnd
import com.sonara.app.service.NotifierListener
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

@Composable
internal fun BackupPanel(onRestored: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf<DataIO.Preview?>(null) }
    var custom by rememberSaveable { mutableStateOf(false) }
    var archive by rememberSaveable { mutableStateOf(true) }
    var labels by rememberSaveable { mutableStateOf(true) }
    var rules by rememberSaveable { mutableStateOf(true) }
    var settings by rememberSaveable { mutableStateOf(true) }
    fun message(text: String) = Toast.makeText(context, text, Toast.LENGTH_LONG).show()

    // The password stays out of saved state; only the choice of data and the target document survive recreation.
    var password by remember { mutableStateOf<CharArray?>(null) }
    var askPassword by remember { mutableStateOf(false) }
    var selectedOnly by rememberSaveable { mutableStateOf(false) }
    var pendingUri by rememberSaveable { mutableStateOf<Uri?>(null) }
    var lockedUri by remember { mutableStateOf<Uri?>(null) }
    var wrongPassword by remember { mutableStateOf(false) }

    fun export(uri: Uri, secret: CharArray) {
        busy = true
        scope.launch {
            val ok = withContext(NonCancellable) {
                try {
                    DataIO.export(context, uri, !selectedOnly || archive, !selectedOnly || settings,
                        !selectedOnly || rules, !selectedOnly || labels, password = secret)
                } finally {
                    secret.fill('\u0000')
                }
            }
            busy = false
            message(if (ok) appString(R.string.backup_saved) else appString(R.string.export_failed_check_storage_space_and))
        }
    }

    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val secret = password
        password = null
        when {
            uri == null -> secret?.fill('\u0000')
            // The activity was recreated while the picker was open, so ask for the password again.
            secret == null -> pendingUri = uri
            else -> export(uri, secret)
        }
    }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            busy = true
            if (DataIO.isProtected(context, uri)) {
                wrongPassword = false
                lockedUri = uri
            } else {
                preview = DataIO.inspect(context, uri)
                if (preview == null) message(appString(R.string.file_unavailable_damaged_or_unsupported))
            }
            busy = false
        }
    }
    SubTitle(appString(R.string.backup))
    ButtonRow {
        MainButton(appString(R.string.export_all), Modifier.weight(1f), enabled = !busy) {
            custom = false
            selectedOnly = false
            askPassword = true
        }
        SoftButton(appString(R.string.restore), Modifier.weight(1f), enabled = !busy) {
            open.launch(arrayOf("*/*"))
        }
    }
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    RowGroup {
        ListRow(appString(R.string.choose_what_to_export), enabled = !busy, onClick = { custom = !custom }) {
            Icon(if (custom) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown, null)
        }
        if (custom) {
            BackupOption(appString(R.string.rules), rules) { rules = it }
            BackupOption(appString(R.string.full_history_with_labels), archive) { archive = it }
            if (!archive) BackupOption(appString(R.string.entries_with_ml_labels), labels) { labels = it }
            BackupOption(appString(R.string.settings_and_sounds), settings) { settings = it }
            Box(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                SoftButton(appString(R.string.export_selected), Modifier.fillMaxWidth(),
                    enabled = !busy && (archive || labels || rules || settings)) {
                    selectedOnly = true
                    askPassword = true
                }
            }
        }
    }
    Hint(appString(R.string.backup_encrypted_hint))
    if (askPassword || pendingUri != null) NewPasswordDialog(
        enabled = !busy,
        onDismiss = {
            // Do not leave behind the empty document that the picker has already created.
            pendingUri?.let { uri ->
                runCatching { DocumentsContract.deleteDocument(context.contentResolver, uri) }
            }
            pendingUri = null
            askPassword = false
        },
    ) { secret ->
        val uri = pendingUri
        pendingUri = null
        askPassword = false
        if (uri != null) export(uri, secret) else {
            password = secret
            val kind = if (selectedOnly) "Partial" else "Backup"
            save.launch("Sonara_${kind}_${LocalDate.now()}.sonara")
        }
    }
    lockedUri?.let { uri ->
        RestorePasswordDialog(
            enabled = !busy,
            failed = wrongPassword,
            onEdit = { wrongPassword = false },
            onDismiss = { lockedUri = null },
        ) { secret ->
            busy = true
            wrongPassword = false
            scope.launch {
                val copy = try {
                    DataIO.inspect(context, uri, password = secret)
                } finally {
                    secret.fill('\u0000')
                }
                if (copy == null) wrongPassword = true else {
                    preview = copy
                    lockedUri = null
                }
                busy = false
            }
        }
    }
    preview?.let { copy ->
        DisposableEffect(copy) { onDispose { if (!busy) copy.close() } }
        AlertDialog(onDismissRequest = { if (!busy) preview = null }, shape = MaterialTheme.shapes.large,
            title = { Text(appString(R.string.restore_sonara)) },
            text = {
                Text(buildString {
                    append(appString(R.string.backup_summary, copy.rules, copy.records, copy.labels, copy.melodies))
                    append(appString(R.string.entries_will_be_added_app_rules))
                    if (copy.hasSettings) append(appString(R.string.settings_will_be_restored))
                })
            },
            confirmButton = {
                MainButton(appString(R.string.restore), enabled = !busy) {
                    busy = true
                    scope.launch {
                        withContext(NonCancellable) {
                            val result = copy.use { DataIO.restore(context, it) }
                            if (result == null) message(appString(R.string.couldn_t_restore_data))
                            else {
                                onRestored()
                                runCatching { Dnd.apply(context) }
                                NotifierListener.instance?.updateStatusNote()
                                NotifierListener.requestSweep()
                                message(appString(R.string.rules_imported_new_entries, result.rules, result.records, result.restoredLabels))
                            }
                            preview = null
                            busy = false
                        }
                    }
                }
            },
            dismissButton = { PlainButton(appString(R.string.cancel), enabled = !busy) { preview = null } })
    }
}

@Composable
private fun NewPasswordDialog(enabled: Boolean, onDismiss: () -> Unit, onConfirm: (CharArray) -> Unit) {
    var first by remember { mutableStateOf("") }
    var second by remember { mutableStateOf("") }
    var visible by remember { mutableStateOf(false) }
    val differs = second.isNotEmpty() && first != second
    AlertDialog(onDismissRequest = { if (enabled) onDismiss() }, shape = MaterialTheme.shapes.large,
        title = { Text(appString(R.string.backup_password_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                Text(appString(R.string.password_cannot_be_recovered))
                PasswordField(first, { first = it }, appString(R.string.password), "backup-password",
                    visible, enabled) { visible = !visible }
                PasswordField(second, { second = it }, appString(R.string.password_repeat), "backup-password-repeat",
                    visible, enabled)
                if (differs) Text(appString(R.string.passwords_differ),
                    color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                Text(appString(R.string.password_min_length, BackupCrypto.MIN_PASSWORD),
                    style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            MainButton(appString(R.string.export_confirm),
                enabled = enabled && first.length >= BackupCrypto.MIN_PASSWORD && first == second) {
                onConfirm(first.toCharArray())
            }
        },
        dismissButton = { PlainButton(appString(R.string.cancel), enabled = enabled, onClick = onDismiss) })
}

@Composable
private fun RestorePasswordDialog(enabled: Boolean, failed: Boolean, onEdit: () -> Unit, onDismiss: () -> Unit,
                                  onConfirm: (CharArray) -> Unit) {
    var value by remember { mutableStateOf("") }
    var visible by remember { mutableStateOf(false) }
    AlertDialog(onDismissRequest = { if (enabled) onDismiss() }, shape = MaterialTheme.shapes.large,
        title = { Text(appString(R.string.enter_backup_password)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                PasswordField(value, { value = it; onEdit() }, appString(R.string.password), "restore-password",
                    visible, enabled) { visible = !visible }
                if (failed) Text(appString(R.string.wrong_password_or_damaged_file),
                    color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                if (!enabled) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            MainButton(appString(R.string.restore), enabled = enabled && value.isNotEmpty()) {
                onConfirm(value.toCharArray())
            }
        },
        dismissButton = { PlainButton(appString(R.string.cancel), enabled = enabled, onClick = onDismiss) })
}

/** A password input. The show/hide button appears only when [onToggle] is given. */
@Composable
private fun PasswordField(value: String, change: (String) -> Unit, label: String, tag: String,
                          visible: Boolean, enabled: Boolean, onToggle: (() -> Unit)? = null) {
    OutlinedTextField(value, change, Modifier.fillMaxWidth().testTag(tag), enabled = enabled,
        label = { Text(label) }, singleLine = true,
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        trailingIcon = onToggle?.let { toggle ->
            {
                IconButton(onClick = toggle) {
                    Icon(if (visible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                        appString(if (visible) R.string.hide_password else R.string.show_password))
                }
            }
        })
}

@Composable
private fun BackupOption(label: String, checked: Boolean, change: (Boolean) -> Unit) {
    ListRow(label, Modifier.toggleable(checked, role = Role.Checkbox, onValueChange = change)) {
        Checkbox(checked, null)
    }
}
