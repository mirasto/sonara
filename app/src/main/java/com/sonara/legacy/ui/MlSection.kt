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
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

@Composable
internal fun MlSection(onReview: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { Prefs.get(context) }
    val db = remember { Db.get(context) }
    val scope = rememberCoroutineScope()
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

    var advanced by remember { mutableStateOf(false) }
    val pending by remember(db) { reviewFlow(db).map { it.size } }.collectAsState(initial = 0)
    Hint("Sonara вчиться на ваших мітках. Правила мають пріоритет.")
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            result?.let { Text("Точність прогнозів · ${it.overall.accuracy()}") }
            Text("Навчальних прикладів · $count", fontWeight = FontWeight.Bold)
            androidx.compose.material3.FilledTonalButton(onClick = onReview) { Text("Перевірити прогнози · $pending") }
        }
    }
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    notice?.let { Text(it) }
    androidx.compose.material3.FilledTonalButton(onClick = { advanced = !advanced }) {
        Text(if (advanced) "Згорнути" else "Додаткові налаштування")
    }
    if (!advanced) return
    result?.let { ValidationReport(it) }
    Text(stats, style = MaterialTheme.typography.bodySmall)
    Text("Пороги прогнозу", style = MaterialTheme.typography.titleMedium)
    Hint("Поріг — мінімальна впевненість для дії. Нижче порога сповіщення дозволяється. Для вібрації діє поріг «Зі звуком».")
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
    Hint("Оцінюється кінцева дія ML з пропуском непевних випадків, без явних правил. Мала вибірка дає нестійку оцінку.")
}

@Composable
internal fun RebuildModel() {
    val db = Db.get(LocalContext.current)
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    Hint("Після зміни міток модель оновлюється автоматично. Тут можна навчити її повторно на всіх мітках.")
    OutlinedButton(enabled = !busy, onClick = {
        busy = true
        scope.launch {
            try {
                val total = withContext(Dispatchers.IO) { Ml.rebuild(db) }
                notice = "Навчання завершено · $total"
            } catch (_: Exception) {
                notice = "Не вдалося оновити модель"
            } finally { busy = false }
        }
    }) { Text("Перебудувати модель") }
    notice?.let { Text(it) }
}
