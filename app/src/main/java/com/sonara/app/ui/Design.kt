package com.sonara.app.ui

import com.sonara.app.AppLanguage.string as appString
import com.sonara.app.R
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** Bundled with the app because Sonara has no internet access. License: licenses/Manrope-OFL.txt. */
@OptIn(ExperimentalTextApi::class)
private val Manrope = FontFamily(listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold).map {
    // The regular weight is slightly heavier for legibility at small sizes.
    val weight = if (it == FontWeight.Normal) 500 else it.weight
    Font(R.font.manrope, it, variationSettings = FontVariation.Settings(FontVariation.weight(weight)))
})

private fun Typography.withFamily(family: FontFamily) = Typography(
    displayLarge.copy(fontFamily = family), displayMedium.copy(fontFamily = family), displaySmall.copy(fontFamily = family),
    headlineLarge.copy(fontFamily = family), headlineMedium.copy(fontFamily = family), headlineSmall.copy(fontFamily = family),
    titleLarge.copy(fontFamily = family), titleMedium.copy(fontFamily = family), titleSmall.copy(fontFamily = family),
    bodyLarge.copy(fontFamily = family), bodyMedium.copy(fontFamily = family), bodySmall.copy(fontFamily = family),
    labelLarge.copy(fontFamily = family), labelMedium.copy(fontFamily = family), labelSmall.copy(fontFamily = family),
)

internal data class Appearance(val theme: String = "system", val rules: Boolean = true, val calls: Boolean = false, val compact: Boolean = true,
    val homeToday: Boolean = false, val homeLabels: Boolean = false, val homeRecent: Boolean = false,
    val hideBackground: Boolean = true, val groupApps: Boolean = true)
internal val LocalAppearance = staticCompositionLocalOf { Appearance() }
internal val LocalDark = staticCompositionLocalOf { false }

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
internal fun SonaraTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("sonara", 0) }
    fun current() = Appearance(prefs.getString("theme", null) ?: "system",
        prefs.getBoolean("showRules", true), prefs.getBoolean("callsEnabled", false), prefs.getBoolean("compact", true),
        homeToday = prefs.getBoolean("homeToday", false), homeLabels = prefs.getBoolean("homeLabels", false),
        homeRecent = prefs.getBoolean("homeRecent", false),
        hideBackground = prefs.getBoolean("hideBackground", true),
        groupApps = prefs.getBoolean("groupApps", true))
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
        primary = Color(0xFF7DAAFF), onPrimary = Color(0xFF06235F),
        primaryContainer = Color(0xFF1C3468), onPrimaryContainer = Color(0xFFD8E5FF),
        secondary = Color(0xFFA9C4FF), secondaryContainer = Color(0xFF1C3468), onSecondaryContainer = Color(0xFFD8E5FF),
        background = Color(0xFF090C14), onBackground = Color(0xFFEDF1FB),
        surface = Color(0xFF151A26), onSurface = Color(0xFFEDF1FB),
        surfaceVariant = Color(0xFF242B3C), onSurfaceVariant = Color(0xFFAAB5CB),
        surfaceContainer = Color(0xFF151A26), surfaceContainerHigh = Color(0xFF151A26),
        surfaceContainerHighest = Color(0xFF242B3C),
        outline = Color(0xFF8994AA), outlineVariant = Color(0xFF293143),
    ) else lightColorScheme(
        primary = Color(0xFF0052E6), onPrimary = Color.White,
        primaryContainer = Color(0xFFDCE8FF), onPrimaryContainer = Color(0xFF0A3A9E),
        secondary = Color(0xFF3959B1), secondaryContainer = Color(0xFFDCE8FF), onSecondaryContainer = Color(0xFF0A3A9E),
        background = Color(0xFFF3F6FC), onBackground = Color(0xFF0C1630),
        surface = Color.White, onSurface = Color(0xFF0C1630),
        surfaceVariant = Color(0xFFE3E9F6), onSurfaceVariant = Color(0xFF4C5872),
        surfaceContainer = Color.White, surfaceContainerHigh = Color.White,
        surfaceContainerHighest = Color(0xFFE3E9F6),
        outline = Color(0xFF6F7A90), outlineVariant = Color(0xFFE0E6F2),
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
    val type = remember { Typography().withFamily(Manrope) }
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
            titleMedium = type.titleMedium.copy(fontWeight = FontWeight.Bold),
            titleSmall = type.titleSmall.copy(fontSize = if (small) 14.sp else 16.sp, lineHeight = if (small) 18.sp else 22.sp, fontWeight = FontWeight.Bold)
        ), colorScheme = colors, shapes = Shapes(
            medium = RoundedCornerShape(18.dp), large = RoundedCornerShape(22.dp)
        ), content = content)
    }
}

@Composable
internal fun PageTitle(title: String) {
    Text(title, Modifier.padding(start = 4.dp, top = 14.dp, bottom = 8.dp).semantics { heading() },
        style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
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
internal fun ChoiceRow(options: List<Pair<String, String>>, current: String, tag: String,
                       choose: (String) -> Unit) {
    Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.padding(top = 8.dp)) {
        Row(Modifier.fillMaxWidth().selectableGroup().padding(3.dp).height(IntrinsicSize.Min)) {
            for ((key, label) in options) {
                val selected = current == key
                val colors = MaterialTheme.colorScheme
                Surface(shape = RoundedCornerShape(15.dp),
                    color = androidx.compose.animation.animateColorAsState(if (selected) colors.surface else colors.surfaceVariant, label = "choice").value,
                    contentColor = if (selected) colors.primary else colors.onSurfaceVariant,
                    modifier = Modifier.weight(label.length.coerceIn(5, 9).toFloat() + 4f)
                        .fillMaxHeight().clip(MaterialTheme.shapes.medium).testTag("$tag-$key")
                        .selectable(selected, interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null, role = androidx.compose.ui.semantics.Role.RadioButton) { choose(key) }) {
                    Box(Modifier.heightIn(min = 44.dp), contentAlignment = androidx.compose.ui.Alignment.Center) {
                        Text(label, style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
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
