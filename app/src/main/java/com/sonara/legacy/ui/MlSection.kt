package com.sonara.legacy.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sonara.legacy.data.*
import com.sonara.legacy.ml.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

@Composable
internal fun MlSection() {
    val context = LocalContext.current
    val prefs = remember { Prefs.get(context) }
    val db = remember { Db.get(context) }
    val scope = rememberCoroutineScope()
    var enabled by remember { mutableStateOf(prefs.mlEnabled) }
    var policy by remember { mutableStateOf(prefs.mlPolicy()) }
    var stats by remember { mutableStateOf(Ml.stats()) }
    var busy by remember { mutableStateOf(false) }
    var result by remember(policy) { mutableStateOf<Validation?>(null) }
    var notice by remember(policy) { mutableStateOf<String?>(null) }
    val count by remember(db) { db.notifDao().labeledCount() }.collectAsState(initial = 0)
    LaunchedEffect(db, count) {
        runCatching { Ml.ensureLoaded(db) }
        stats = Ml.stats()
        result = null
    }

    val tips = context.getSharedPreferences("sonara_legacy", 0)
    var showTip by remember { mutableStateOf(!tips.getBoolean("mlTipRead", false)) }
    if (showTip) {
        Card {
            Column(Modifier.padding(16.dp)) {
                Text("Як навчити Sonara", style = MaterialTheme.typography.titleMedium)
                Text("В архіві відкрийте рекламу й виберіть «Блокувати». Для чеків виберіть «Тихо», для важливих повідомлень — «Зі звуком». Переглядайте непевні рішення у «Потребують перевірки».")
                TextButton(onClick = {
                    tips.edit().putBoolean("mlTipRead", true).apply()
                    showTip = false
                }) { Text("Зрозуміло") }
            }
        }
    }
    SwitchRow("ML для застосунків без правил", enabled) { enabled = it; prefs.mlEnabled = it }
    Hint("Для одного застосунку виберіть «Розумна обробка» у його картці. Явні правила мають пріоритет.")
    SwitchRow("Захист важливих сповіщень", policy.protect) {
        prefs.mlProtect = it
        policy = prefs.mlPolicy()
    }
    Hint("У режимі ML розпізнані коди входу, попередження безпеки й банківські операції проходять зі звуком. Тиша та вібрація зберігають пріоритет.")

    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Навчальних прикладів · $count", fontWeight = FontWeight.Bold)
            Text(stats, style = MaterialTheme.typography.bodySmall)
            Text("Архів → Потребують перевірки", style = MaterialTheme.typography.labelLarge)
        }
    }
    Text("Пороги прогнозу", style = MaterialTheme.typography.titleMedium)
    Hint("Збіг із однозначним шаблоном цього застосунку використовує вашу мітку. Якщо модель сумнівається або мітки суперечать одна одній, Sonara дозволяє сповіщення й пропонує його перевірити.")
    for (action in listOf(Action.ALLOW, Action.SILENCE, Action.BLOCK)) {
        var position by remember(policy, action) { mutableFloatStateOf(policy.threshold(action)) }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            ActionChip(action)
            Text("${(position * 100).roundToInt()}%", fontWeight = FontWeight.SemiBold)
        }
        Slider(value = position, onValueChange = { position = it }, valueRange = .50f.. .99f,
            steps = 48, enabled = !busy, onValueChangeFinished = {
                val value = (position * 100).roundToInt() / 100f
                when (action) {
                    Action.ALLOW -> prefs.mlThreshold = value
                    Action.SILENCE -> prefs.mlQuiet = value
                    Action.BLOCK -> prefs.mlBlock = value
                }
                policy = prefs.mlPolicy()
            })
    }
    Text("Перевірка точності", style = MaterialTheme.typography.titleMedium)
    Hint("Потрібно щонайменше 5 різних позначених повідомлень. Окрема модель навчається на старіших прикладах і перевіряється на останніх 20%. Перевірка не змінює робочої моделі.")
    Button(enabled = !busy && count >= 5, modifier = Modifier.fillMaxWidth(), onClick = {
        busy = true
        val snapshot = policy
        scope.launch {
            try {
                val report = withContext(Dispatchers.Default) { validate(db.notifDao().labeled(), snapshot) }
                if (snapshot == policy) {
                    result = report
                    notice = if (report == null) "Недостатньо різних прикладів після видалення повторів" else null
                }
            } catch (_: Exception) {
                notice = "Не вдалося перевірити модель"
            } finally { busy = false }
        }
    }) { Text("Перевірити точність") }
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    notice?.let { Text(it) }
    result?.let { ValidationReport(it) }
    OutlinedButton(enabled = !busy, onClick = {
        busy = true
        scope.launch {
            try {
                val total = withContext(Dispatchers.IO) { Ml.rebuild(db) }
                stats = Ml.stats()
                notice = "Навчання завершено · $total"
            } catch (_: Exception) {
                notice = "Не вдалося оновити модель"
            } finally { busy = false }
        }
    }) { Text("Перенавчити модель") }
    Hint("Зміна мітки в архіві автоматично запускає перенавчання на телефоні.")
}

private fun ResultCounts.accuracy() = "${(correct * 100.0 / total).roundToInt()}% · $correct з $total"

@Composable
private fun ValidationReport(report: Validation) {
    val all = report.overall
    Card {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(all.accuracy(), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text("Навчання · ${report.trained}   Перевірка · ${all.total}")
            Text("Пропущено через невпевненість · ${all.review}")
            Text("Помилково приглушено або заблоковано важливих · ${all.missedAlerts}")
            if (all.blocks > 0) Text("Правильних блокувань · ${all.correctBlocks} з ${all.blocks}")
            HorizontalDivider()
            Text("Збіги з вашими мітками", fontWeight = FontWeight.SemiBold)
            report.byLabel.forEach { (label, n) -> Text("${actionName(label)} · ${n.accuracy()}") }
            Text("За застосунками", fontWeight = FontWeight.SemiBold)
            report.byApp.forEach { (app, n) -> Text("$app · ${n.accuracy()}") }
        }
    }
    Hint("Оцінюється кінцева дія ML із захистом і пропуском непевних випадків, без явних правил. Мала вибірка дає нестійку оцінку.")
}
