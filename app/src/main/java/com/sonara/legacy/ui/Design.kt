package com.sonara.legacy.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import android.content.SharedPreferences
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

internal data class Appearance(val theme: String = "system", val rules: Boolean = true, val calls: Boolean = false)
internal val LocalAppearance = staticCompositionLocalOf { Appearance() }
internal val LocalDark = staticCompositionLocalOf { false }

@Composable
internal fun SonaraTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("sonara_legacy", 0) }
    fun current() = Appearance(prefs.getString("theme", null) ?: "system",
        prefs.getBoolean("showRules", true), prefs.getBoolean("callsEnabled", false))
    var appearance by remember(prefs) { mutableStateOf(current()) }
    DisposableEffect(prefs) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> appearance = current() }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val dark = when (appearance.theme) {
        "dark" -> true
        "light" -> false
        else -> isSystemInDarkTheme()
    }
    val colors = if (dark) darkColorScheme(
        primary = Color(0xFFAEC6FF), onPrimary = Color(0xFF092A66),
        primaryContainer = Color(0xFF243F77), onPrimaryContainer = Color(0xFFE1EBFF),
        secondaryContainer = Color(0xFF284779), onSecondaryContainer = Color(0xFFE5EFFF),
        background = Color(0xFF101216), surface = Color(0xFF1B1E25),
        surfaceVariant = Color(0xFF282D36), onSurfaceVariant = Color(0xFFB8C0CE),
    ) else lightColorScheme(
        primary = Color(0xFF2257CC), onPrimary = Color.White,
        primaryContainer = Color(0xFFE4EDFF), onPrimaryContainer = Color(0xFF123D9A),
        secondaryContainer = Color(0xFFDCE8FF), onSecondaryContainer = Color(0xFF123D9A),
        background = Color(0xFFF2F4F8), surface = Color.White,
        onSurface = Color(0xFF121C2E), onBackground = Color(0xFF121C2E),
        surfaceVariant = Color(0xFFEBEFF5), onSurfaceVariant = Color(0xFF536177),
    )
    SideEffect {
        (context as? android.app.Activity)?.window?.let { window ->
            window.statusBarColor = colors.background.toArgb()
            window.navigationBarColor = colors.surface.toArgb()
            WindowCompat.getInsetsController(window, window.decorView).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
    }
    val type = Typography()
    CompositionLocalProvider(LocalAppearance provides appearance, LocalDark provides dark) {
        MaterialTheme(typography = type.copy(
            bodySmall = type.bodySmall.copy(fontSize = 14.sp, lineHeight = 20.sp),
            titleSmall = type.titleMedium.copy(fontWeight = FontWeight.SemiBold)
        ), colorScheme = colors, shapes = Shapes(
        medium = RoundedCornerShape(18.dp), large = RoundedCornerShape(24.dp)
        ), content = content)
    }
}

@Composable
internal fun PageTitle(title: String) {
    Text(title, Modifier.padding(top = 22.dp, bottom = 12.dp),
        style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
}

@Composable
internal fun SearchBox(query: String, hint: String, update: (String) -> Unit) {
    val surface = MaterialTheme.colorScheme.surface
    TextField(query, update, Modifier.fillMaxWidth(), singleLine = true, shape = CircleShape,
        placeholder = { Text(hint) },
        leadingIcon = { Icon(Icons.Outlined.Search, null) },
        trailingIcon = if (query.isEmpty()) null else {
            { IconButton(onClick = { update("") }) { Icon(Icons.Outlined.Close, "Очистити пошук") } }
        },
        colors = TextFieldDefaults.colors(
            focusedContainerColor = surface, unfocusedContainerColor = surface,
            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
        ))
}

@Composable
internal fun SignalBackdrop(active: Boolean, modifier: Modifier) {
    Canvas(modifier) {
        val colors = if (active) listOf(Color(0xFF173DA6), Color(0xFF2164D8))
            else listOf(Color(0xFF344054), Color(0xFF52617B))
        drawRect(Brush.linearGradient(colors))
        val levels = listOf(8, 16, 26, 18, 40, 26, 60, 33, 18, 40, 72, 44, 24, 34, 19, 9)
        levels.forEachIndexed { i, level ->
            val x = size.width - (levels.size - i + 1) * 9.dp.toPx()
            val half = level.dp.toPx() / 2
            drawLine(Color.White.copy(alpha = 0.12f), Offset(x, center.y - half),
                Offset(x, center.y + half), 5.dp.toPx(), StrokeCap.Round)
        }
    }
}

@Composable
internal fun ChoiceRow(options: List<Pair<String, String>>, current: String, tag: String,
                       choose: (String) -> Unit) {
    Surface(shape = MaterialTheme.shapes.medium, modifier = Modifier.padding(top = 8.dp)) {
        Row(Modifier.fillMaxWidth().selectableGroup().padding(4.dp).height(IntrinsicSize.Min)) {
            for ((key, label) in options) {
                val selected = current == key
                val colors = MaterialTheme.colorScheme
                Surface(shape = MaterialTheme.shapes.medium,
                    color = if (selected) colors.primaryContainer else colors.surface,
                    contentColor = if (selected) colors.onPrimaryContainer else colors.onSurface,
                    modifier = Modifier.weight(label.length.coerceIn(5, 9).toFloat() + 4f)
                        .fillMaxHeight().testTag("$tag-$key")
                        .selectable(selected, role = androidx.compose.ui.semantics.Role.RadioButton) { choose(key) }) {
                    Box(Modifier.heightIn(min = 44.dp), contentAlignment = androidx.compose.ui.Alignment.Center) {
                        Text(label, style = MaterialTheme.typography.labelLarge,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    }
                }
            }
        }
    }
}
