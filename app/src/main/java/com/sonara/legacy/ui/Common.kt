package com.sonara.legacy.ui

import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import com.sonara.legacy.data.Action

fun actionName(a: String): String = when (a) {
    Action.ALLOW -> "Зі звуком"
    Action.SILENCE -> "Тихо"
    Action.BLOCK -> "Блокувати"
    Action.ML -> "Вибір ML"
    else -> "Типово"
}

@Composable
fun actionColor(a: String): Color = when (a) {
    Action.BLOCK -> MaterialTheme.colorScheme.error
    Action.ML -> MaterialTheme.colorScheme.primary
    Action.ALLOW -> if (androidx.compose.foundation.isSystemInDarkTheme()) Color(0xFF79E3BA) else Color(0xFF006448)
    else -> MaterialTheme.colorScheme.onSurfaceVariant
}

@Composable
fun ActionChip(action: String) {
    Surface(
        color = actionColor(action).copy(alpha = 0.15f),
        contentColor = actionColor(action),
        shape = CircleShape,
    ) {
        Text(
            actionName(action),
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
        )
    }
}

fun appIconBitmap(context: Context, pkg: String): ImageBitmap? = try {
    context.packageManager.getApplicationIcon(pkg).toBitmap(96, 96).asImageBitmap()
} catch (_: PackageManager.NameNotFoundException) {
    null
} catch (_: Exception) {
    null
}

@Composable
fun AppIcon(pkg: String, context: Context, sizeDp: Int = 36) {
    val bmp = remember(pkg) { appIconBitmap(context, pkg) }
    if (bmp != null) {
        Image(bmp, contentDescription = null, modifier = Modifier.size(sizeDp.dp).clip(CircleShape))
    } else {
        Surface(
            modifier = Modifier.size(sizeDp.dp),
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceVariant,
        ) {}
    }
}
