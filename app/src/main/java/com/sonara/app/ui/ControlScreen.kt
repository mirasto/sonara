package com.sonara.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.sonara.app.AppLanguage.string as appString
import com.sonara.app.R

internal const val CONTROL_APPS = "apps"
internal const val CONTROL_RULES = "rules"
internal const val CONTROL_CALLS = "calls"

/** Everything that decides how notifications and calls are handled: apps, rules and numbers. */
@Composable
internal fun ControlScreen(modifier: Modifier, part: String, onPart: (String) -> Unit, onArchive: () -> Unit) {
    val showRules = LocalAppearance.current.rules
    // The Rules section can be hidden in Appearance while its rules keep working.
    val current = if (part == CONTROL_RULES && !showRules) CONTROL_APPS else part
    Column(modifier.fillMaxSize()) {
        Column(Modifier.padding(horizontal = 14.dp)) {
            PageTitle(appString(R.string.control))
            ChoiceRow(listOfNotNull(
                CONTROL_APPS to appString(R.string.apps),
                (CONTROL_RULES to appString(R.string.rules)).takeIf { showRules },
                CONTROL_CALLS to appString(R.string.calls),
            ), current, "control", onPart)
            Spacer(Modifier.height(8.dp))
        }
        when (current) {
            CONTROL_RULES -> RulesScreen(Modifier.weight(1f), onArchive)
            CONTROL_CALLS -> Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CallsSection()
                Spacer(Modifier.height(16.dp))
            }
            else -> AppsScreen(Modifier.weight(1f))
        }
    }
}
