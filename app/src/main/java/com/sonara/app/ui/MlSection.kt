package com.sonara.app.ui

import com.sonara.app.AppLanguage.string as appString
import com.sonara.app.R
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.semantics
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
    var confirmReset by remember { mutableStateOf(false) }
    var rebuilding by remember { mutableStateOf(false) }
    var rebuildNotice by remember { mutableStateOf<String?>(null) }
    Hint(appString(R.string.sonara_learns_from_your_labels_rules))
    Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val percent = result?.let { "${(it.overall.correct * 100.0 / it.overall.total).roundToInt()}%" } ?: "—"
        NumberTile(percent, appString(R.string.settings_accuracy), Modifier.weight(1f))
        NumberTile(count.toString(), appString(R.string.settings_examples), Modifier.weight(1f))
    }
    MainButton(appString(R.string.review_predictions, pending), Modifier.fillMaxWidth(), Icons.Outlined.Psychology,
        onClick = onReview)
    if (busy || rebuilding) LinearProgressIndicator(Modifier.fillMaxWidth())
    notice?.let { Text(it) }
    rebuildNotice?.let { Text(it) }
    RowGroup {
        ListRow(if (advanced) appString(R.string.collapse) else appString(R.string.advanced_settings),
            onClick = { advanced = !advanced }) {
            Icon(if (advanced) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown, null)
        }
    }
    if (advanced) {
        SubTitle(appString(R.string.accuracy_check))
        result?.let { ValidationReport(it) }
        Hint(stats)
        Hint(appString(R.string.add_at_least_distinct_labeled_messages))
        SoftButton(appString(R.string.check_accuracy), Modifier.fillMaxWidth(), enabled = !busy && count >= 5) {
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
        }

        SubTitle(appString(R.string.prediction_thresholds))
        RowGroup {
            for (action in listOf(Action.ALLOW, Action.SILENCE, Action.BLOCK)) {
                var position by remember(policy, action) { mutableFloatStateOf(policy.threshold(action)) }
                val color = actionColor(action)
                Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(actionName(action), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                        Text("${(position * 100).roundToInt()}%", style = MaterialTheme.typography.titleSmall, color = color)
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
                        }, colors = SliderDefaults.colors(thumbColor = color, activeTrackColor = color,
                            inactiveTrackColor = MaterialTheme.colorScheme.surfaceVariant,
                            activeTickColor = Color.Transparent, inactiveTickColor = Color.Transparent))
                }
            }
        }
        Hint(appString(R.string.each_action_needs_a_minimum_confidence))
    }
    RowGroup {
        if (advanced) ActionRow(appString(R.string.reset_prediction_thresholds), Icons.Outlined.Tune,
            enabled = !busy && policy != MlPolicy(), trailing = { Chevron() }) {
            prefs.resetPredictionThresholds()
            policy = prefs.mlPolicy()
        }
        ActionRow(appString(R.string.rebuild_model), Icons.Outlined.Psychology,
            enabled = !rebuilding && !busy, trailing = { Chevron() }) {
            rebuilding = true
            scope.launch {
                try {
                    val total = withContext(Dispatchers.IO) { Ml.rebuild(db) }
                    rebuildNotice = appString(R.string.training_complete, total)
                } catch (_: Exception) {
                    rebuildNotice = appString(R.string.couldn_t_update_the_model)
                } finally { rebuilding = false }
            }
        }
        ActionRow(appString(R.string.reset_training), Icons.Outlined.Delete,
            tint = MaterialTheme.colorScheme.error, enabled = !busy) { confirmReset = true }
    }
    Hint(appString(R.string.the_model_updates_automatically_when_labels))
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
}

@Composable
private fun NumberTile(value: String, label: String, modifier: Modifier) {
    Surface(shape = MaterialTheme.shapes.medium, modifier = modifier.fillMaxHeight()) {
        Column(Modifier.padding(14.dp).semantics(mergeDescendants = true) { }) {
            Text(value, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary)
            Hint(label)
        }
    }
}

@Composable
private fun ActionRow(title: String, icon: ImageVector, tint: Color = MaterialTheme.colorScheme.primary,
                      enabled: Boolean, trailing: @Composable (() -> Unit)? = null, onClick: () -> Unit) =
    ListRow(title, Modifier.alpha(if (enabled) 1f else .45f), icon = icon, tint = tint, enabled = enabled,
        onClick = onClick, trailing = trailing)

private fun ResultCounts.accuracy() = appString(R.string.accuracy_percent, (correct * 100.0 / total).roundToInt(), correct, total)

@Composable
private fun ValidationReport(report: Validation) {
    val all = report.overall
    RowGroup {
        ValueRow(appString(R.string.matches_with_your_labels),
            appString(R.string.settings_matches_count, all.correct, all.total))
        ValueRow(appString(R.string.settings_skipped), all.review.toString())
        ValueRow(appString(R.string.settings_missed), all.missedAlerts.toString(),
            if (all.missedAlerts > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
        if (all.blocks > 0) ValueRow(appString(R.string.settings_correct_blocks),
            appString(R.string.settings_matches_count, all.correctBlocks, all.blocks))
    }
    Hint(appString(R.string.training_counts, report.trained, all.total))
    SubTitle(appString(R.string.settings_by_action))
    RowGroup { report.byLabel.forEach { (label, n) -> ValueRow(actionName(label), n.accuracy()) } }
    SubTitle(appString(R.string.by_app))
    RowGroup { report.byApp.forEach { (app, n) -> ValueRow(app, n.accuracy()) } }
    Hint(appString(R.string.this_measures_the_final_ml_action))
}
