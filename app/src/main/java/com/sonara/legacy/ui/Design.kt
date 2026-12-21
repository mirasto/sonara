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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

internal data class Appearance(val theme: String = "system", val rules: Boolean = true, val calls: Boolean = false)
internal val LocalAppearance = staticCompositionLocalOf { Appearance() }
internal val LocalDark = staticCompositionLocalOf { false }

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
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
        onSurface = Color(0xFFE5F1EC), onBackground = Color(0xFFE5F1EC),
        secondary = Color(0xFFF4C772), outline = Color(0xFF819991),
        surfaceContainer = Color(0xFF24332F), surfaceContainerHigh = Color(0xFF24332F),
        primary = Color(0xFF69DFCB), onPrimary = Color(0xFF00382F),
        primaryContainer = Color(0xFF154D46), onPrimaryContainer = Color(0xFFC2FFF1),
        secondaryContainer = Color(0xFF493D24), onSecondaryContainer = Color(0xFFFFE6AE),
        background = Color(0xFF101716), surface = Color(0xFF192321),
        surfaceVariant = Color(0xFF24332F), onSurfaceVariant = Color(0xFFB7CAC4),
    ) else lightColorScheme(
        secondary = Color(0xFF805604), outline = Color(0xFF768D84),
        surfaceContainer = Color(0xFFE6EFEB), surfaceContainerHigh = Color(0xFFE6EFEB),
        primary = Color(0xFF00695D), onPrimary = Color.White,
        primaryContainer = Color(0xFFD5F5EE), onPrimaryContainer = Color(0xFF004D43),
        secondaryContainer = Color(0xFFFFEBC5), onSecondaryContainer = Color(0xFF594010),
        background = Color(0xFFF2F6F4), surface = Color.White,
        onSurface = Color(0xFF132620), onBackground = Color(0xFF132620),
        surfaceVariant = Color(0xFFE6EFEB), onSurfaceVariant = Color(0xFF435C54),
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
    val type = remember { Typography() }
    // Disable edge stretching so glyphs retain their shape at the end of a fling.
    CompositionLocalProvider(LocalRippleConfiguration provides null, LocalAppearance provides appearance, LocalDark provides dark,
        androidx.compose.foundation.LocalOverscrollConfiguration provides null) {
        MaterialTheme(typography = type.copy(
            bodySmall = type.bodySmall.copy(fontSize = 16.sp, lineHeight = 22.sp),
            bodyMedium = type.bodyMedium.copy(fontSize = 16.sp, lineHeight = 22.sp),
            labelSmall = type.labelSmall.copy(fontSize = 13.sp, lineHeight = 17.sp),
            labelMedium = type.labelMedium.copy(fontSize = 14.sp, lineHeight = 19.sp),
            labelLarge = type.labelLarge.copy(fontSize = 16.sp, lineHeight = 22.sp),
            titleMedium = type.titleMedium.copy(fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold),
            titleSmall = type.titleMedium.copy(fontWeight = FontWeight.SemiBold)
        ), colorScheme = colors, shapes = Shapes(
            medium = RoundedCornerShape(22.dp), large = RoundedCornerShape(28.dp)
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
        val colors = if (active) listOf(Color(0xFF00493F), Color(0xFF007064))
            else listOf(Color(0xFF32453F), Color(0xFF46635C))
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
                        .fillMaxHeight().clip(MaterialTheme.shapes.medium).testTag("$tag-$key")
                        .selectable(selected, interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null, role = androidx.compose.ui.semantics.Role.RadioButton) { choose(key) }) {
                    Box(Modifier.heightIn(min = 44.dp), contentAlignment = androidx.compose.ui.Alignment.Center) {
                        Text(label, style = MaterialTheme.typography.labelMedium,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    }
                }
            }
        }
    }
}
