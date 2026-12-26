package com.sonara.app.ui

import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import android.media.AudioManager
import android.app.Activity
import android.app.role.RoleManager
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.sonara.app.AppLanguage.string as appString
import com.sonara.app.R
import com.sonara.app.data.Action
import com.sonara.app.data.CallRule
import com.sonara.app.data.Db
import com.sonara.app.data.Prefs
import com.sonara.app.logic.CallDecision
import com.sonara.app.logic.CallReason
import com.sonara.app.logic.Modes
import com.sonara.app.logic.NumberInput
import com.sonara.app.logic.NumberMatch
import com.sonara.app.logic.NumberProblem
import com.sonara.app.logic.decideCall
import com.sonara.app.service.Contacts
import com.sonara.app.service.Sounder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.Contacts
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material.icons.outlined.MusicNote

/** Everything about calls in one place: who may call, the number lists, and the ringtone. */
@Composable
internal fun CallsSection() {
    val context = LocalContext.current
    val prefs = remember { Prefs.get(context) }
    val db = remember { Db.get(context) }
    val rules by remember(db) { db.ruleDao().callRules() }.collectAsStateWithLifecycle(initialValue = emptyList())
    val enabled = LocalAppearance.current.calls
    val role = rememberCallRole()

    var ringtone by remember { mutableStateOf(prefs.callRingtone) }
    val refresh = rememberResumeCount()
    var contacts by remember(refresh) { mutableStateOf(Contacts.granted(context)) }
    val phoneMissing = remember(refresh) {
        context.checkSelfPermission(android.Manifest.permission.READ_PHONE_STATE) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
    }
    val needsRole = enabled && !role.held
    val permissions: @Composable () -> Unit = {
        if (needsRole || (enabled && !contacts) || (ringtone && phoneMissing)) {
            SubTitle(appString(R.string.permissions))
            RowGroup {
                if (needsRole) CallRoleAccess(role)
                if (enabled && !contacts) ContactsAccess { contacts = it }
                if (ringtone && phoneMissing) PhoneStateAccess(onlyIfMissing = true)
            }
        }
    }

    RowGroup {
        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 14.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Icons.Outlined.Call, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f)) {
                Text(appString(R.string.call_filter), style = MaterialTheme.typography.titleSmall)
                Text(
                    when {
                        !enabled -> appString(R.string.call_filter_off)
                        !role.held -> appString(R.string.call_filter_needs_access)
                        else -> appString(R.string.call_filter_on, rules.count { it.action == Action.BLOCK },
                            rules.count { it.action == Action.ALLOW })
                    },
                    Modifier.testTag("call-filter-status"),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (needsRole) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            val title = appString(R.string.call_filter)
            Switch(checked = enabled, onCheckedChange = { prefs.callsEnabled = it },
                modifier = Modifier.testTag("toggle-$title").semantics { contentDescription = title })
        }
        // Android keeps the role with Sonara, so the previous spam protection stays off.
        if (!enabled && role.held) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(appString(R.string.call_role_still_held), Modifier.testTag("call-role-held"),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                SoftButton(appString(R.string.change_call_role)) {
                    runCatching { context.startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)) }
                        .onFailure { Toast.makeText(context, appString(R.string.open_the_phone_s_app_settings), Toast.LENGTH_LONG).show() }
                }
            }
        }
    }
    // Missing call access comes first; otherwise permissions close the screen.
    if (needsRole) permissions()
    if (enabled) CallFilter(prefs, db, rules, contacts)
    CallRingtone(prefs, ringtone) { ringtone = it }
    if (!needsRole) permissions()
}

@Composable
private fun CallFilter(prefs: Prefs, db: Db, rules: List<CallRule>, contacts: Boolean) {
    val scope = rememberCoroutineScope()
    var allowedOnly by remember { mutableStateOf(prefs.callMode == "WHITELIST") }
    var nightOnly by remember { mutableStateOf(prefs.nightCallsWhitelistOnly) }
    // A rule with id 0 is new.
    var editing by remember { mutableStateOf<CallRule?>(null) }
    var deleting by remember { mutableStateOf<CallRule?>(null) }

    SubTitle(appString(R.string.who_can_call))
    val noneAllowed = rules.none { it.action == Action.ALLOW }
    RowGroup(Modifier.selectableGroup()) {
        for ((only, title) in listOf(false to R.string.everyone_except_blocked, true to R.string.only_allowed_numbers)) {
            Row(
                Modifier.fillMaxWidth().testTag("call-mode-$only").selectable(
                    selected = allowedOnly == only, role = Role.RadioButton,
                    onClick = { allowedOnly = only; prefs.callMode = if (only) "WHITELIST" else "ALL" },
                ).heightIn(min = 52.dp).padding(horizontal = 14.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(appString(title), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                RadioButton(selected = allowedOnly == only, onClick = null)
            }
        }
        if (!allowedOnly) SwitchRow(appString(R.string.only_allowed_at_night), nightOnly,
            detail = if (!nightOnly) "" else if (prefs.nightEnabled) appString(R.string.night_calls_hours,
                Modes.formatTime(prefs.nightStart), Modes.formatTime(prefs.nightEnd))
            else appString(R.string.night_calls_need_schedule)) {
            nightOnly = it; prefs.nightCallsWhitelistOnly = it
        }
    }
    if (allowedOnly && !noneAllowed) Hint(appString(R.string.only_allowed_numbers_warning))
    val rejectsAtNight = nightOnly && prefs.nightEnabled
    if ((allowedOnly || rejectsAtNight) && noneAllowed) {
        Text(appString(if (allowedOnly) R.string.allowed_list_empty else R.string.allowed_list_empty_at_night),
            Modifier.testTag("allowed-list-empty"), style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error)
    }

    for ((action, title, empty) in listOf(
        Triple(Action.BLOCK, R.string.blocked_numbers_title, R.string.no_blocked_numbers),
        Triple(Action.ALLOW, R.string.allowed_numbers_title, R.string.no_allowed_numbers),
    )) {
        val list = rules.filter { it.action == action }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f).padding(bottom = 6.dp)) { SubTitle(appString(title)) }
            TextButton(onClick = { editing = CallRule(pattern = "", action = action) }, modifier = Modifier.testTag("add-number-$action")) {
                Icon(Icons.Outlined.Add, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(appString(R.string.add_number), style = MaterialTheme.typography.titleSmall)
            }
        }
        RowGroup {
            if (list.isEmpty()) Box(Modifier.fillMaxWidth().padding(14.dp)) { Hint(appString(empty)) }
            list.forEach { rule ->
                Row(Modifier.padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    // Patterns the form cannot represent can only be deleted.
                    val editable = NumberMatch.editable(rule.pattern)
                    Column(Modifier.weight(1f).clickable(enabled = editable,
                        onClickLabel = appString(R.string.edit_number)) { editing = rule }
                        .heightIn(min = 52.dp).padding(horizontal = 14.dp, vertical = 9.dp)) {
                        Text(describe(rule.pattern), style = MaterialTheme.typography.titleSmall)
                        if (rule.hits > 0) Hint(appString(R.string.call_rule_hits, rule.hits))
                    }
                    if (editable) IconButton(onClick = { editing = rule }) {
                        Icon(Icons.Outlined.Edit, appString(R.string.edit_number))
                    }
                    IconButton(onClick = { deleting = rule }) {
                        Icon(Icons.Outlined.Delete, appString(R.string.delete))
                    }
                }
            }
        }
    }
    Hint(appString(R.string.call_filter_notes))

    NumberCheck(rules, allowedOnly, nightOnly && prefs.nightEnabled, contacts)

    editing?.let { rule ->
        NumberDialog(rule, rules, onDismiss = { editing = null }) { saved ->
            editing = null
            scope.launch {
                if (saved.id == 0L) db.ruleDao().insertCallRule(saved) else db.ruleDao().updateCallRule(saved)
            }
        }
    }
    deleting?.let { rule ->
        ConfirmDialog(appString(R.string.delete_number), describe(rule.pattern), { deleting = null }) {
            deleting = null
            scope.launch { db.ruleDao().deleteCallRule(rule.id) }
        }
    }
}

private fun describe(pattern: String): String {
    val value = pattern.trim('*').trim()
    return when (NumberMatch.of(pattern)) {
        NumberMatch.EXACT -> value
        NumberMatch.PREFIX -> appString(R.string.number_starts_with, value)
        NumberMatch.CONTAINS -> appString(R.string.number_contains, value)
        NumberMatch.CUSTOM -> appString(R.string.number_pattern, pattern)
    }
}

/** Digits with a live red or green state. The Ukrainian code is part of the field, not of the input. */
@Composable
private fun NumberField(input: NumberInput, kind: NumberMatch, error: String?, tag: String, onChange: (NumberInput) -> Unit) {
    val digits = input.digits
    val valid = digits.isNotEmpty() && error == null
    val green = actionColor(Action.ALLOW)
    val colors = if (valid) OutlinedTextFieldDefaults.colors(
        focusedBorderColor = green, unfocusedBorderColor = green, focusedLabelColor = green, unfocusedLabelColor = green,
    ) else OutlinedTextFieldDefaults.colors()
    OutlinedTextField(
        // Keep the typed + in the text, so the field never drops what the keyboard sent.
        value = if (input.foreign) "+$digits" else digits, onValueChange = { onChange(kind.read(it, input)) }, singleLine = true,
        label = { Text(appString(R.string.phone_number)) },
        prefix = if (kind == NumberMatch.CONTAINS || input.foreign) null else ({ Text("+${NumberMatch.UKRAINE} ") }),
        isError = error != null, colors = colors,
        supportingText = error?.let { { Text(it) } },
        trailingIcon = if (valid) ({ Icon(Icons.Outlined.Check, appString(R.string.number_is_valid), tint = green) }) else null,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth().testTag(tag),
    )
}

private fun problemText(problem: NumberProblem?): String? = when (problem) {
    NumberProblem.TOO_SHORT -> appString(R.string.number_too_short)
    NumberProblem.EMPTY, null -> null
}

@Composable
internal fun NumberDialog(rule: CallRule, rules: List<CallRule>, onDismiss: () -> Unit, onSave: (CallRule) -> Unit) {
    val new = rule.id == 0L
    var kind by rememberSaveable { mutableStateOf(if (new) NumberMatch.EXACT else NumberMatch.of(rule.pattern)) }
    var foreign by rememberSaveable { mutableStateOf(NumberMatch.isForeign(rule.pattern)) }
    var digits by rememberSaveable { mutableStateOf(kind.clean(rule.pattern, foreign)) }
    var pickedName by rememberSaveable { mutableStateOf("") }
    var history by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    fun pick(number: String, name: String) {
        val picked = NumberMatch.fromPhone(number)
        if (picked == null) {
            Toast.makeText(context, appString(R.string.couldn_t_read_the_number), Toast.LENGTH_LONG).show()
            return
        }
        kind = picked.first
        digits = picked.second.digits
        foreign = picked.second.foreign
        pickedName = name
    }
    var action by rememberSaveable { mutableStateOf(rule.action) }
    val pattern = kind.pattern(digits, foreign)
    val duplicate = pattern?.let { value -> rules.firstOrNull { it.id != rule.id && NumberMatch.same(it.pattern, value) } }
    val error = duplicate?.let {
        appString(if (it.action == Action.BLOCK) R.string.already_blocked else R.string.already_allowed)
    } ?: problemText(kind.problem(digits, foreign))
    if (history) {
        HistoryPicker({ history = false }) { history = false; pick(it.number, it.name) }
        return
    }
    Sheet(
        appString(when {
            !new -> R.string.edit_number
            action == Action.BLOCK -> R.string.block_number
            else -> R.string.allow_number
        }),
        onDismiss,
        footer = {
            ButtonRow {
                PlainButton(appString(R.string.cancel), Modifier.weight(1f), onClick = onDismiss)
                MainButton(appString(R.string.save), Modifier.weight(1f), enabled = pattern != null && duplicate == null) {
                    if (pattern != null) onSave(rule.copy(pattern = pattern, action = action,
                        hits = if (NumberMatch.same(pattern, rule.pattern) && action == rule.action) rule.hits else 0))
                }
            }
        },
    ) {
        if (!new) ChoiceRow(listOf(
            Action.BLOCK to appString(R.string.list_blocked),
            Action.ALLOW to appString(R.string.list_allowed),
        ), action, "number-list") { action = it }
        NumberSources({ history = true }, ::pick)
        NumberField(NumberInput(digits, foreign), kind, error, "number-input") {
            digits = it.digits; foreign = it.foreign; pickedName = ""
        }
        if (pickedName.isNotBlank()) Hint(appString(R.string.contact_name, pickedName))
        ChoiceRow(listOf(
            NumberMatch.EXACT.name to appString(R.string.match_exact),
            NumberMatch.PREFIX.name to appString(R.string.match_prefix),
            NumberMatch.CONTAINS.name to appString(R.string.match_contains),
        ), kind.name, "number-match") {
            kind = NumberMatch.valueOf(it)
            if (kind == NumberMatch.CONTAINS) foreign = false
            digits = kind.clean(digits, foreign)
        }
        Hint(appString(when (kind) {
            NumberMatch.PREFIX -> R.string.match_prefix_hint
            NumberMatch.CONTAINS -> R.string.match_contains_hint
            else -> R.string.match_exact_hint
        }))
    }
}

/** Show the decision the screening service would make, without a real call. */
@Composable
private fun NumberCheck(rules: List<CallRule>, allowedOnly: Boolean, nightOnly: Boolean, contacts: Boolean) {
    val context = LocalContext.current
    var digits by rememberSaveable { mutableStateOf("") }
    var foreign by rememberSaveable { mutableStateOf(false) }
    SubTitle(appString(R.string.check_a_number))
    val problem = NumberMatch.EXACT.problem(digits, foreign)
    NumberField(NumberInput(digits, foreign), NumberMatch.EXACT, problemText(problem), "number-check") {
        digits = it.digits; foreign = it.foreign
    }
    val number = NumberMatch.EXACT.pattern(digits, foreign)
    if (number == null) {
        Hint(appString(R.string.check_a_number_hint))
        return
    }
    var contact by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(number, contacts) {
        contact = null
        contact = withContext(Dispatchers.IO) { runCatching { Contacts.name(context, number) }.getOrNull() }
    }
    val day = decideCall(number, rules, allowedOnly) { contact != null }
    val night = decideCall(number, rules, true) { contact != null }
    contact?.let { Hint(appString(R.string.contact_name, it)) }
    RowGroup {
        if (!allowedOnly && nightOnly && night.block != day.block) {
            Verdict(day, appString(R.string.by_day))
            Verdict(night, appString(R.string.by_night))
        } else Verdict(day)
    }
    if (!contacts && (day.block || (nightOnly && night.block))) Hint(appString(R.string.contacts_unknown))
}

@Composable
private fun Verdict(decision: CallDecision, period: String = "") {
    val pattern = decision.rule?.let { describe(it.pattern) }.orEmpty()
    val reason = when (decision.reason) {
        CallReason.ALLOWED_NUMBER -> appString(R.string.reason_allowed, pattern)
        CallReason.BLOCKED_NUMBER -> appString(R.string.reason_blocked, pattern)
        CallReason.CONTACT -> appString(R.string.reason_contact)
        CallReason.NOT_ON_ALLOWED_LIST -> appString(R.string.reason_not_allowed)
        CallReason.NO_RULE -> appString(R.string.reason_no_rule)
    }
    val color = if (decision.block) MaterialTheme.colorScheme.error else actionColor(Action.ALLOW)
    Row(Modifier.fillMaxWidth().testTag("number-verdict").padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(actionIcon(if (decision.block) Action.BLOCK else Action.ALLOW), null, Modifier.size(22.dp), tint = color)
        Column(Modifier.weight(1f)) {
            Text((period + appString(if (decision.block) R.string.will_be_blocked else R.string.will_ring))
                .replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.titleSmall, color = color)
            Hint(reason)
        }
    }
}

@Composable
private fun CallRingtone(prefs: Prefs, enabled: Boolean, onEnabled: (Boolean) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var alertMode by remember { mutableStateOf(prefs.callAlertMode) }
    var ringUri by remember { mutableStateOf(prefs.callRingUri) }
    var name by remember { mutableStateOf("") }
    LaunchedEffect(ringUri) { name = withContext(Dispatchers.IO) { ringName(context, ringUri) } }
    DisposableEffect(Unit) { onDispose { Sounder.stopPreview() } }
    fun select(uri: String) {
        val previous = prefs.callRingUri
        prefs.callRingUri = uri
        ringUri = uri
        deleteReplacedSound(context, previous)
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            @Suppress("DEPRECATION")
            select(result.data?.getParcelableExtra<Uri>(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)?.toString().orEmpty())
        }
    }
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val copy = copySoundFile(context, uri)
            if (copy != null) select(copy)
            else Toast.makeText(context, appString(R.string.couldn_t_read_the_file), Toast.LENGTH_SHORT).show()
        }
    }

    SubTitle(appString(R.string.ringtone_in_dnd))
    RowGroup {
        SwitchRow(appString(R.string.play_sonara_ringtone), enabled, detail = appString(R.string.play_sonara_ringtone_hint)) {
            onEnabled(it); prefs.callRingtone = it
        }
    }
    if (!enabled) return
    AlertModeChips(alertMode) { alertMode = it; prefs.callAlertMode = it }
    RowGroup {
        ListRow(appString(R.string.ringtone, name), icon = Icons.Outlined.MusicNote)
        ListRow(appString(R.string.choose_a_ringtone), onClick = {
            picker.launch(ringPickerIntent(RingtoneManager.TYPE_RINGTONE, prefs.callRingUri, appString(R.string.ringtone_alt)))
        }, trailing = { Chevron() })
        ListRow(appString(R.string.custom_file), onClick = { filePicker.launch(arrayOf("audio/*")) }, trailing = { Chevron() })
        if (ringUri.isNotBlank()) ListRow(appString(R.string.restore_system_sound), onClick = { select("") })
        ListRow(appString(R.string.label_test), onClick = {
            if (context.getSystemService(AudioManager::class.java).getStreamVolume(AudioManager.STREAM_RING) == 0) {
                Sounder.stopPreview()
                Toast.makeText(context, appString(R.string.ring_volume_is_off), Toast.LENGTH_SHORT).show()
            } else if (!Sounder.testCall(context)) {
                Toast.makeText(context, appString(R.string.couldn_t_play_sound), Toast.LENGTH_SHORT).show()
            }
        })
    }
    Hint(appString(R.string.use_the_phone_s_ring_volume))
}

// Android access for calls

internal class CallRole(val held: Boolean, val available: Boolean, val declined: Boolean, val request: () -> Unit)

@Composable
internal fun rememberCallRole(): CallRole {
    val context = LocalContext.current
    val manager = context.getSystemService(RoleManager::class.java)
    val role = RoleManager.ROLE_CALL_SCREENING
    val refresh = rememberResumeCount()
    var returned by rememberSaveable { mutableStateOf(false) }
    var results by remember { mutableIntStateOf(0) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        returned = true
        results++
    }
    val available = manager?.isRoleAvailable(role) == true
    val held = remember(refresh, results) { available && manager?.isRoleHeld(role) == true }
    return CallRole(held, available, returned) {
        runCatching { launcher.launch(requireNotNull(manager).createRequestRoleIntent(role)) }
            .onFailure { returned = true }
    }
}

@Composable
internal fun CallRoleAccess(role: CallRole) {
    val context = LocalContext.current
    Column(Modifier.fillMaxWidth()) {
        if (role.available) {
            PermissionRow(appString(R.string.caller_id), role.held, appString(R.string.android_allows_one_caller_id_and),
                Icons.Outlined.Call) {
                if (role.held) context.startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))
                else role.request()
            }
        }
        if (!role.held && (role.declined || !role.available)) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Hint(appString(R.string.access_not_granted_in_default_apps))
                SoftButton(appString(R.string.default_apps)) {
                    runCatching { context.startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)) }
                        .onFailure { Toast.makeText(context, appString(R.string.open_the_phone_s_app_settings), Toast.LENGTH_LONG).show() }
                }
            }
        }
    }
}

@Composable
internal fun PhoneStateAccess(onlyIfMissing: Boolean = false) = RuntimeAccess(
    android.Manifest.permission.READ_PHONE_STATE,
    appString(R.string.phone_state), appString(R.string.phone_state_hint), Icons.Outlined.PhoneAndroid, onlyIfMissing,
)

@Composable
internal fun ContactsAccess(onChange: (Boolean) -> Unit = {}) = RuntimeAccess(
    android.Manifest.permission.READ_CONTACTS,
    appString(R.string.contacts_access), appString(R.string.contacts_access_hint), Icons.Outlined.Contacts,
    onChange = onChange,
)

@Composable
internal fun CallHistoryAccess() = RuntimeAccess(
    android.Manifest.permission.READ_CALL_LOG,
    appString(R.string.call_history_access), appString(R.string.call_history_access_hint), Icons.Outlined.History,
)

@Composable
private fun RuntimeAccess(
    permission: String, title: String, detail: String, icon: ImageVector,
    onlyIfMissing: Boolean = false, onChange: (Boolean) -> Unit = {},
) {
    val context = LocalContext.current
    val refresh = rememberResumeCount()
    var granted by remember(refresh) { mutableStateOf(
        context.checkSelfPermission(permission) == android.content.pm.PackageManager.PERMISSION_GRANTED) }
    // After repeated denials Android no longer shows the dialog, so open app settings instead.
    var denied by rememberSaveable { mutableStateOf(false) }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        granted = it
        val activity = context.findActivity()
        denied = !it && activity != null &&
            !androidx.core.app.ActivityCompat.shouldShowRequestPermissionRationale(activity, permission)
        onChange(it)
    }
    if (granted && onlyIfMissing) return
    PermissionRow(title, granted, detail, icon) {
        if (granted || denied) context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:${context.packageName}")))
        else request.launch(permission)
    }
}
