package com.sonara.legacy.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
internal fun SonaraTheme(content: @Composable () -> Unit) {
    val colors = if (isSystemInDarkTheme()) darkColorScheme(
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
    MaterialTheme(colorScheme = colors, shapes = Shapes(
        medium = RoundedCornerShape(18.dp), large = RoundedCornerShape(24.dp)
    ), content = content)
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
