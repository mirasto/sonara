package com.sonara.app.ui

import com.sonara.app.AppLanguage.string as appString
import com.sonara.app.R
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sonara.app.data.Action
import com.sonara.app.data.Db
import com.sonara.app.data.Traffic
import java.time.LocalDate
import java.time.ZoneId

@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun StatisticsSection() {
    val context = LocalContext.current
    val dao = remember { Db.get(context).notifDao() }
    var days by rememberSaveable { mutableIntStateOf(1) }
    val today = LocalDate.now()
    val traffic by key(days, today) {
        remember {
            val zone = ZoneId.systemDefault()
            val from = if (days == 0) Long.MIN_VALUE else today.minusDays(days - 1L).atStartOfDay(zone).toInstant().toEpochMilli()
            val until = if (days == 0) Long.MAX_VALUE else today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
            dao.traffic(from, until)
        }.collectAsState(initial = emptyList())
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(1 to appString(R.string.today), 7 to appString(R.string.days), 30 to appString(R.string.days_alt), 0 to appString(R.string.all_time_alt)).forEach { (n, label) ->
            FilterChip(days == n, { days = n }, { Text(label) })
        }
    }
    val total = traffic.sumOf { it.total }
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.primaryContainer) {
        Column(Modifier.fillMaxWidth().padding(18.dp)) {
            Text(appString(R.string.total_notifications))
            Text(total.toString(), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                listOf(
                    Action.ALLOW to traffic.sumOf { it.allowed },
                    Action.SILENCE to traffic.sumOf { it.quiet },
                    Action.BLOCK to traffic.sumOf { it.blocked },
                ).forEach { (action, n) ->
                    Column {
                        Text(n.toString(), style = MaterialTheme.typography.titleLarge)
                        Text(actionName(action), style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }
    Hint(appString(R.string.decisions_for_saved_notifications_excluding_calls))
    if (total == 0) return
    val hours = remember(traffic) {
        IntArray(24).apply { traffic.forEach { this[it.hour] += it.total } }
    }
    val peak = hours.indices.maxBy { hours[it] }
    Text(appString(R.string.by_hour), style = MaterialTheme.typography.titleMedium)
    Row(Modifier.fillMaxWidth().height(94.dp), horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.Bottom) {
        hours.forEachIndexed { index, value ->
            Box(Modifier.weight(1f).height((2 + 92f * value / hours[peak]).dp)
                .background(if (index == peak) MaterialTheme.colorScheme.primary
                    else if (value == 0) MaterialTheme.colorScheme.outlineVariant
                    else MaterialTheme.colorScheme.primary.copy(alpha = .55f), RoundedCornerShape(4.dp)))
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        listOf("00", "06", "12", "18", "23").forEach { Text(it, style = MaterialTheme.typography.labelSmall) }
    }
    Text(appString(R.string.hourly_peak, peak, hours[peak]))
    Text(appString(R.string.ml_decisions), style = MaterialTheme.typography.titleMedium)
    Text(appString(R.string.label_stats, traffic.sumOf { it.reviewed }, traffic.sumOf { it.corrected }))
    Hint(appString(R.string.a_correction_is_a_label_that))
    Text(appString(R.string.by_app), style = MaterialTheme.typography.titleMedium)
    val apps = remember(traffic) {
        traffic.groupBy { it.pkg }.values.map { rows -> rows.first() to rows.sumOf { it.total } }
            .sortedByDescending { it.second }
    }
    var expanded by remember(days) { mutableStateOf(false) }
    apps.take(if (expanded) apps.size else 10).forEach { (app, n) -> TrafficRow(app, n, total) }
    if (apps.size > 10) androidx.compose.material3.FilledTonalButton(onClick = { expanded = !expanded }) {
        Text(if (expanded) appString(R.string.collapse) else appString(R.string.show_all, apps.size))
    }
}

@Composable
private fun TrafficRow(app: Traffic, n: Int, total: Int) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        AppIcon(app.pkg, LocalContext.current, 32)
        Column(Modifier.weight(1f)) {
            Text(app.name.ifBlank { app.pkg }, maxLines = 1)
            LinearProgressIndicator(progress = { n.toFloat() / total }, modifier = Modifier.fillMaxWidth())
        }
        Text(n.toString(), fontWeight = FontWeight.SemiBold)
    }
}
