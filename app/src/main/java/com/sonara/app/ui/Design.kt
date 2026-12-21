package com.sonara.app.ui

import com.sonara.app.AppLanguage.string as appString
import com.sonara.app.R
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

internal data class Appearance(val theme: String = "system", val rules: Boolean = true, val calls: Boolean = false, val compact: Boolean = true)
internal val LocalAppearance = staticCompositionLocalOf { Appearance() }
internal val LocalDark = staticCompositionLocalOf { false }

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
internal fun SonaraTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("sonara", 0) }
    fun current() = Appearance(prefs.getString("theme", null) ?: "system",
        prefs.getBoolean("showRules", true), prefs.getBoolean("callsEnabled", false), prefs.getBoolean("compact", true))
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
        onSurface = Color(0xFFEEF1FB), onBackground = Color(0xFFEEF1FB),
        secondary = Color(0xFFA9BDFF), outline = Color(0xFF8994AA),
        surfaceContainer = Color(0xFF232937), surfaceContainerHigh = Color(0xFF232937),
        primary = Color(0xFF94ABFF), onPrimary = Color(0xFF092269),
        primaryContainer = Color(0xFF2D437D), onPrimaryContainer = Color(0xFFE2E9FF),
        secondaryContainer = Color(0xFF262F48), onSecondaryContainer = Color(0xFFD6E1FF),
        background = Color(0xFF101216), surface = Color(0xFF1A1D24),
        surfaceVariant = Color(0xFF232937), onSurfaceVariant = Color(0xFFB9C2D5),
    ) else lightColorScheme(
        secondary = Color(0xFF3959B1), outline = Color(0xFF788399),
        surfaceContainer = Color(0xFFE9EDF5), surfaceContainerHigh = Color(0xFFE9EDF5),
        primary = Color(0xFF4263EB), onPrimary = Color.White,
        primaryContainer = Color(0xFFDBE5FF), onPrimaryContainer = Color(0xFF183989),
        secondaryContainer = Color(0xFFE9EEFF), onSecondaryContainer = Color(0xFF25429E),
        background = Color(0xFFF5F7FA), surface = Color.White,
        onSurface = Color(0xFF182033), onBackground = Color(0xFF182033),
        surfaceVariant = Color(0xFFE9EDF5), onSurfaceVariant = Color(0xFF48556D),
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
        val small = appearance.compact
        MaterialTheme(typography = type.copy(
            bodySmall = type.bodySmall.copy(fontSize = if (small) 13.sp else 15.sp, lineHeight = if (small) 17.sp else 20.sp),
            bodyMedium = type.bodyMedium.copy(fontSize = if (small) 14.sp else 16.sp),
            labelSmall = type.labelSmall.copy(fontSize = if (small) 11.sp else 13.sp),
            labelMedium = type.labelMedium.copy(fontSize = if (small) 12.sp else 14.sp),
            labelLarge = type.labelLarge.copy(fontSize = if (small) 13.sp else 15.sp),
            titleMedium = type.titleMedium.copy(fontWeight = FontWeight.SemiBold),
            titleSmall = type.titleSmall.copy(fontSize = if (small) 14.sp else 16.sp, lineHeight = if (small) 18.sp else 22.sp, fontWeight = FontWeight.SemiBold)
        ), colorScheme = colors, shapes = Shapes(
            medium = RoundedCornerShape(22.dp), large = RoundedCornerShape(28.dp)
        ), content = content)
    }
}

@Composable
internal fun PageTitle(title: String) {
    Text(title, Modifier.padding(top = 13.dp, bottom = 9.dp),
        style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
}

@Composable
internal fun SearchBox(query: String, hint: String, update: (String) -> Unit) {
    val surface = MaterialTheme.colorScheme.surface
    TextField(query, update, Modifier.fillMaxWidth(), singleLine = true, shape = CircleShape,
        placeholder = { Text(hint) },
        leadingIcon = { Icon(Icons.Outlined.Search, null) },
        trailingIcon = if (query.isEmpty()) null else {
            { IconButton(onClick = { update("") }) { Icon(Icons.Outlined.Close, appString(R.string.clear_search)) } }
        },
        colors = TextFieldDefaults.colors(
            focusedContainerColor = surface, unfocusedContainerColor = surface,
            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
        ))
}

@Composable
internal fun SignalBackdrop(active: Boolean, modifier: Modifier) {
    Canvas(modifier) {
        val colors = if (active) listOf(Color(0xFF233B98), Color(0xFF4263EB))
            else listOf(Color(0xFF313B51), Color(0xFF465675))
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
                    color = androidx.compose.animation.animateColorAsState(if (selected) colors.primaryContainer else colors.surface, label = "choice").value,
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

@Composable
internal fun AnimatedDialogSurface(content: @Composable () -> Unit) {
    val progress = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(Unit) { progress.animateTo(1f, androidx.compose.animation.core.tween(170)) }
    Surface(Modifier.graphicsLayer {
        alpha = progress.value
        scaleX = .94f + .06f * progress.value
        scaleY = scaleX
    }, shape = MaterialTheme.shapes.large, content = content)
}
