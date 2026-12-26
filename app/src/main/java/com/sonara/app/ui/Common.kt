package com.sonara.app.ui

import android.content.ContextWrapper
import android.app.Activity
import com.sonara.app.AppLanguage.string as appString
import com.sonara.app.R
import android.content.Context
import android.util.LruCache
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import com.sonara.app.data.Action

/** Inside a dialog the context is a wrapper around the activity, not the activity itself. */
internal fun Context.findActivity(): Activity? =
    generateSequence(this) { (it as? ContextWrapper)?.baseContext }.filterIsInstance<Activity>().firstOrNull()

fun actionName(a: String): String = when (a) {
    Action.ALLOW -> appString(R.string.action_sound)
    Action.SILENCE -> appString(R.string.action_quiet)
    Action.BLOCK -> appString(R.string.action_block)
    Action.ML -> appString(R.string.ml_decides)
    else -> appString(R.string.no_rule)
}

@Composable
fun actionColor(a: String): Color = when (a) {
    Action.BLOCK -> MaterialTheme.colorScheme.error
    Action.ML -> if (LocalDark.current) Color(0xFFD9B6FF) else Color(0xFF7130A7)
    Action.SILENCE -> if (LocalDark.current) Color(0xFFA4D5FF) else Color(0xFF175C9D)
    Action.ALLOW -> if (LocalDark.current) Color(0xFF79E3BA) else Color(0xFF006448)
    else -> MaterialTheme.colorScheme.onSurfaceVariant
}

@Composable
fun ActionChip(action: String, prefix: String = "") {
    Surface(
        color = actionColor(action).copy(alpha = 0.15f),
        contentColor = actionColor(action),
        shape = CircleShape,
    ) {
        Text(
            prefix + actionName(action),
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

// Keep at most 64 small thumbnails. Never retain a Context or Drawable.
private val icons = LruCache<String, ImageBitmap>(64)

@Composable
fun AppIcon(pkg: String, context: Context, sizeDp: Int = 36) {
    var bitmap by remember(pkg) { mutableStateOf(icons.get(pkg)) }
    LaunchedEffect(pkg) {
        if (bitmap == null) bitmap = withContext(Dispatchers.IO) {
            runCatching {
                context.packageManager.getApplicationIcon(pkg).toBitmap(96, 96).asImageBitmap()
            }.getOrNull()?.also { icons.put(pkg, it) }
        }
    }
    val image = bitmap
    if (image != null) {
        Image(image, contentDescription = null, modifier = Modifier.size(sizeDp.dp).clip(CircleShape))
    } else {
        Surface(
            modifier = Modifier.size(sizeDp.dp),
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceVariant,
        ) {}
    }
}
