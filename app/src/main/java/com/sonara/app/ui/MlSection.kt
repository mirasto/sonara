package com.sonara.app.ui

import com.sonara.app.AppLanguage.string as appString
import com.sonara.app.R
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sonara.app.data.*
import com.sonara.app.ml.*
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
    Hint(appString(R.string.sonara_learns_from_your_labels_rules))
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            result?.let { Text(appString(R.string.prediction_accuracy, it.overall.accuracy())) }
            Text(appString(R.string.training_examples, count), fontWeight = FontWeight.Bold)
            androidx.compose.material3.FilledTonalButton(onClick = onReview) { Text(appString(R.string.review_predictions, pending)) }
        }
    }
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    notice?.let { Text(it) }
    androidx.compose.material3.FilledTonalButton(onClick = { advanced = !advanced }) {
        Text(if (advanced) appString(R.string.collapse) else appString(R.string.advanced_settings))
    }
    var confirmReset by remember { mutableStateOf(false) }
    Button(
        enabled = !busy,
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError
        ),
        onClick = { confirmReset = true }
    ) { Text(appString(R.string.reset_training)) }
    if (confirmReset) ConfirmDialog(
        appString(R.string.reset_training), appString(R.string.reset_training_warning),
        onDismiss = { confirmReset = false }
    ) {
        confirmReset = false
        busy = true
        scope.launch {
            try {
                withContext(kotlinx.coroutines.NonCancellable) { Ml.resetTraining(db) }
                result = null
                stats = Ml.stats()
                notice = appString(R.string.training_reset)
            } catch (_: android.database.SQLException) {
                notice = appString(R.string.training_reset_failed)
            } finally { busy = false }
        }
    }
    if (!advanced) return
    result?.let { ValidationReport(it) }
    Text(stats, style = MaterialTheme.typography.bodySmall)
    Text(appString(R.string.prediction_thresholds), style = MaterialTheme.typography.titleMedium)
    Hint(appString(R.string.each_action_needs_a_minimum_confidence))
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
    OutlinedButton(enabled = !busy && policy != MlPolicy(), onClick = {
        prefs.resetPredictionThresholds()
        policy = prefs.mlPolicy()
    }) { Text(appString(R.string.reset_prediction_thresholds)) }
    Text(appString(R.string.accuracy_check), style = MaterialTheme.typography.titleMedium)
    Hint(appString(R.string.add_at_least_distinct_labeled_messages))
    Button(enabled = !busy && count >= 5, modifier = Modifier.fillMaxWidth(), onClick = {
        busy = true
        val snapshot = policy
        scope.launch {
            try {
                val report = withContext(Dispatchers.Default) { validate(db.notifDao().labeled(), snapshot) }
                if (snapshot == policy) {
                    result = report
                    notice = if (report == null) appString(R.string.too_few_distinct_examples_after_removing) else null
                }
            } catch (_: Exception) {
                notice = appString(R.string.couldn_t_test_the_model)
            } finally { busy = false }
        }
    }) { Text(appString(R.string.check_accuracy)) }

}

private fun ResultCounts.accuracy() = appString(R.string.accuracy_percent, (correct * 100.0 / total).roundToInt(), correct, total)

@Composable
private fun ValidationReport(report: Validation) {
    val all = report.overall
    Card {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(all.accuracy(), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text(appString(R.string.training_counts, report.trained, all.total))
            Text(appString(R.string.skipped_due_to_uncertainty, all.review))
            Text(appString(R.string.important_alerts_mistakenly_silenced_or_blocked, all.missedAlerts))
            if (all.blocks > 0) Text(appString(R.string.correct_blocks_of, all.correctBlocks, all.blocks))
            HorizontalDivider()
            Text(appString(R.string.matches_with_your_labels), fontWeight = FontWeight.SemiBold)
            report.byLabel.forEach { (label, n) -> Text("${actionName(label)} · ${n.accuracy()}") }
            Text(appString(R.string.by_app), fontWeight = FontWeight.SemiBold)
            report.byApp.forEach { (app, n) -> Text("$app · ${n.accuracy()}") }
        }
    }
    Hint(appString(R.string.this_measures_the_final_ml_action))
}

@Composable
internal fun RebuildModel() {
    val db = Db.get(LocalContext.current)
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    Hint(appString(R.string.the_model_updates_automatically_when_labels))
    OutlinedButton(enabled = !busy, onClick = {
        busy = true
        scope.launch {
            try {
                val total = withContext(Dispatchers.IO) { Ml.rebuild(db) }
                notice = appString(R.string.training_complete, total)
            } catch (_: Exception) {
                notice = appString(R.string.couldn_t_update_the_model)
            } finally { busy = false }
        }
    }) { Text(appString(R.string.rebuild_model)) }
    notice?.let { Text(it) }
}
