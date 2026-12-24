package com.sonara.app.ui

import com.sonara.app.AppLanguage.string as appString
import com.sonara.app.R
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp

@Composable
internal fun SonaraGuide() {
    SubTitle(appString(R.string.getting_started))
    RowGroup {
        Topic(appString(R.string.how_do_i_turn_on_filtering),
            appString(R.string.in_settings_open_required_permissions_grant),
            appString(R.string.to_replace_the_system_sound_sonara))
        Topic(appString(R.string.what_do_the_three_actions_mean),
            appString(R.string.sound_lets_the_current_mode_alert),
            appString(R.string.sonara_processes_notifications_after_android_posts))
        Topic(appString(R.string.how_do_i_label_a_notification),
            appString(R.string.open_a_notification_and_choose_an),
            appString(R.string.the_count_shows_the_group_size))
    }

    SubTitle(appString(R.string.learning_and_rules))
    RowGroup {
        Topic(appString(R.string.do_i_need_to_label_every),
            appString(R.string.no_machine_learning_ml_uses_the),
            appString(R.string.a_question_mark_means_ml_is))
        Topic(appString(R.string.how_do_i_know_when_ml),
            appString(R.string.in_apps_no_examples_means_you),
            appString(R.string.recognizes_patterns_requires_three_distinct_labeled))
        Topic(appString(R.string.what_takes_priority_over_a_label),
            appString(R.string.sonara_checks_content_first_then_the),
            appString(R.string.a_label_teaches_the_model_by))
        Topic(appString(R.string.how_do_i_separate_messages_from),
            appString(R.string.in_rules_tap_create_rule_and),
            appString(R.string.if_you_fill_in_both_fields),
            appString(R.string.for_content_rules_matching_both_app))
        Topic(appString(R.string.how_do_thresholds_and_accuracy_checks),
            appString(R.string.each_action_needs_a_minimum_confidence),
            appString(R.string.in_machine_learning_check_accuracy_against))
    }

    SubTitle(appString(R.string.sound_and_calls))
    RowGroup {
        Topic(appString(R.string.how_do_i_change_or_mute),
            appString(R.string.sonara_uses_the_current_android_notification),
            appString(R.string.in_apps_open_an_app_tap))
        Topic(appString(R.string.why_does_the_sound_differ_from),
            appString(R.string.check_filtering_notification_access_and_do),
            appString(R.string.check_volume_headphones_night_mode_and))
        Topic(appString(R.string.how_do_i_filter_calls),
            appString(R.string.in_calls_turn_on_filtering_and),
            appString(R.string.in_allowed_only_mode_add_the))
    }

    SubTitle(appString(R.string.settings_and_data))
    RowGroup {
        Topic(appString(R.string.how_do_i_change_the_layout),
            appString(R.string.in_appearance_change_the_theme_card))
        Topic(appString(R.string.what_do_the_statistics_show),
            appString(R.string.statistics_count_decisions_for_saved_notifications))
        Topic(appString(R.string.where_is_my_data_stored),
            appString(R.string.sonara_processes_notifications_and_trains_ml),
            appString(R.string.back_up_important_data_before_resetting))
    }
}

@Composable
private fun Topic(question: String, vararg paragraphs: String) {
    var open by rememberSaveable { mutableStateOf(false) }
    val turn by animateFloatAsState(if (open) 180f else 0f, label = "topic")
    Column(Modifier.fillMaxWidth()) {
        ListRow(question, Modifier.semantics { stateDescription = if (open) appString(R.string.expanded) else appString(R.string.collapsed) },
            onClick = { open = !open }) {
            Icon(Icons.Outlined.KeyboardArrowDown, null, Modifier.rotate(turn))
        }
        AnimatedVisibility(open) {
            Column(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (paragraph in paragraphs) Text(paragraph, style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
