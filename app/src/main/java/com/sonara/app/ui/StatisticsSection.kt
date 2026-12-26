package com.sonara.app.ui

import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.sonara.app.AppLanguage.string as appString
import com.sonara.app.R
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sonara.app.data.Action
import com.sonara.app.data.Db
import com.sonara.app.data.Traffic
import java.time.LocalDate
import java.time.ZoneId

/** The current date, checked on each resume and again at midnight while the screen is visible. */
@Composable
internal fun rememberToday(): LocalDate {
    var today by remember { mutableStateOf(LocalDate.now()) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                today = LocalDate.now()
                val midnight = today.plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
                delay((midnight - System.currentTimeMillis()).coerceAtLeast(1_000))
            }
        }
    }
    return today
}

@Composable
internal fun StatisticsSection() {
    val context = LocalContext.current
    val dao = remember { Db.get(context).notifDao() }
    var days by rememberSaveable { mutableIntStateOf(1) }
    val today = rememberToday()
    val traffic by key(days, today) {
        remember {
            val zone = ZoneId.systemDefault()
            val from = if (days == 0) Long.MIN_VALUE else today.minusDays(days - 1L).atStartOfDay(zone).toInstant().toEpochMilli()
            val until = if (days == 0) Long.MAX_VALUE else today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
            dao.traffic(from, until)
        }.collectAsStateWithLifecycle(initialValue = emptyList())
    }
    ChoiceRow(listOf(1 to appString(R.string.today), 7 to appString(R.string.days), 30 to appString(R.string.days_alt),
        0 to appString(R.string.all_time_alt)).map { (n, label) -> "$n" to label }, "$days", "stats-days") { days = it.toInt() }
    val total = traffic.sumOf { it.total }
    val counts = listOf(
        Action.ALLOW to traffic.sumOf { it.allowed },
        Action.SILENCE to traffic.sumOf { it.quiet },
        Action.BLOCK to traffic.sumOf { it.blocked },
    )
    SubTitle("${appString(R.string.total_notifications)} · $total")
    Surface(shape = MaterialTheme.shapes.medium) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row {
                counts.forEach { (action, n) ->
                    Column(Modifier.weight(1f)) {
                        Text(n.toString(), style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold, color = actionColor(action))
                        Hint(actionName(action))
                    }
                }
            }
            if (total > 0) SplitBar(counts, total, Modifier.fillMaxWidth())
        }
    }
    if (total == 0) {
        Hint(appString(R.string.decisions_for_saved_notifications_excluding_calls))
        return
    }
    val hours = remember(traffic) {
        IntArray(24).apply { traffic.forEach { this[it.hour] += it.total } }
    }
    val peak = hours.indices.maxBy { hours[it] }
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.Bottom) {
        Column(Modifier.weight(1f)) { SubTitle(appString(R.string.by_hour)) }
        Hint(appString(R.string.hourly_peak, peak, hours[peak]))
    }
    Surface(shape = MaterialTheme.shapes.medium) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth().height(94.dp), horizontalArrangement = Arrangement.spacedBy(3.dp),
                verticalAlignment = Alignment.Bottom) {
                hours.forEachIndexed { index, value ->
                    Box(Modifier.weight(1f).height((2 + 92f * value / hours[peak]).dp)
                        .background(if (index == peak) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(4.dp)))
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                listOf("00:00", "06:00", "12:00", "18:00", "23:00").forEach {
                    Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
    SubTitle(appString(R.string.by_app))
    val apps = remember(traffic) {
        traffic.groupBy { it.pkg }.values.map { rows -> rows to rows.sumOf { it.total } }
            .sortedByDescending { it.second }
    }
    var expanded by remember(days) { mutableStateOf(false) }
    RowGroup {
        apps.take(if (expanded) apps.size else 10).forEach { (rows, n) -> TrafficRow(rows, n, apps.first().second) }
    }
    if (apps.size > 10) SoftButton(if (expanded) appString(R.string.collapse) else appString(R.string.show_all, apps.size),
        Modifier.fillMaxWidth()) { expanded = !expanded }
    SubTitle(appString(R.string.ml_decisions))
    RowGroup {
        ValueRow(appString(R.string.settings_labeled_by_you), traffic.sumOf { it.reviewed }.toString())
        ValueRow(appString(R.string.settings_corrected), traffic.sumOf { it.corrected }.toString())
    }
    Hint(appString(R.string.a_correction_is_a_label_that))
    Hint(appString(R.string.decisions_for_saved_notifications_excluding_calls))
}

/** Parts of [total] as colored segments; the rest of the width stays empty. */
@Composable
private fun SplitBar(counts: List<Pair<String, Int>>, total: Int, modifier: Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        counts.filter { it.second > 0 }.forEach { (action, n) ->
            Spacer(Modifier.weight(n.toFloat()).height(8.dp).background(actionColor(action), CircleShape))
        }
        val rest = total - counts.sumOf { it.second }
        if (rest > 0) Spacer(Modifier.weight(rest.toFloat()))
    }
}

@Composable
private fun TrafficRow(rows: List<Traffic>, n: Int, largest: Int) {
    val app = rows.first()
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        AppIcon(app.pkg, LocalContext.current, 32)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(app.name.ifBlank { app.pkg }, style = MaterialTheme.typography.titleSmall, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
            SplitBar(listOf(
                Action.ALLOW to rows.sumOf { it.allowed },
                Action.SILENCE to rows.sumOf { it.quiet },
                Action.BLOCK to rows.sumOf { it.blocked },
            ), largest, Modifier.fillMaxWidth())
        }
        Text(n.toString(), style = MaterialTheme.typography.titleSmall)
    }
}
