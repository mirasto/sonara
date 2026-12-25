package com.sonara.app.ui

import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import com.sonara.app.AppLanguage.string as appString
import com.sonara.app.R
import com.sonara.app.data.Action

private val ButtonShape = RoundedCornerShape(15.dp)

/** A rounded card that draws a divider between its visible children. Usually filled with [ListRow]. */
@Composable
internal fun RowGroup(modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.surface,
                      content: @Composable () -> Unit) {
    val line = MaterialTheme.colorScheme.outlineVariant
    var edges by remember { mutableStateOf(emptyList<Int>()) }
    Surface(modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = color) {
        Layout(content, Modifier.drawWithContent {
            drawContent()
            edges.forEach { drawLine(line, Offset(0f, it.toFloat()), Offset(size.width, it.toFloat()), 1.dp.toPx()) }
        }) { measurables, constraints ->
            val rows = measurables.map { it.measure(constraints.copy(minHeight = 0)) }.filter { it.height > 0 }
            val tops = rows.runningFold(0) { y, row -> y + row.height }
            layout(constraints.maxWidth, tops.last().coerceIn(constraints.minHeight, constraints.maxHeight)) {
                edges = tops.drop(1).dropLast(1)
                rows.forEachIndexed { i, row -> row.placeRelative(0, tops[i]) }
            }
        }
    }
}

/** One item of a grouped card inside a lazy list, where [RowGroup] cannot hold all rows. */
@Composable
internal fun GroupedItem(first: Boolean, last: Boolean, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val top = if (first) 18.dp else 0.dp
    val bottom = if (last) 18.dp else 0.dp
    Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(top, top, bottom, bottom)) {
        if (!first) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        content()
    }
}

/** Title with an optional icon, detail and trailing control. */
@Composable
internal fun ListRow(title: String, modifier: Modifier = Modifier, detail: String = "", icon: ImageVector? = null,
                     tint: Color = MaterialTheme.colorScheme.primary, enabled: Boolean = true,
                     onClick: (() -> Unit)? = null, leading: @Composable (() -> Unit)? = null,
                     trailing: @Composable (() -> Unit)? = null) {
    val row: @Composable () -> Unit = {
        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 14.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (leading != null) leading()
            else if (icon != null) Icon(icon, null, Modifier.size(22.dp), tint = tint)
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                if (detail.isNotEmpty()) Hint(detail)
            }
            trailing?.invoke()
        }
    }
    if (onClick == null) Box(modifier) { row() }
    else Surface(onClick = onClick, enabled = enabled, modifier = modifier, color = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurface, content = row)
}

@Composable
internal fun Chevron() = Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null,
    tint = MaterialTheme.colorScheme.onSurfaceVariant)

/** A name on the left and its value on the right. */
@Composable
internal fun ValueRow(title: String, value: String, color: Color = MaterialTheme.colorScheme.onSurface) =
    ListRow(title, trailing = { Text(value, style = MaterialTheme.typography.titleSmall, color = color) })

/** The main action of a screen. */
@Composable
internal fun MainButton(text: String, modifier: Modifier = Modifier, icon: ImageVector? = null, enabled: Boolean = true,
                        danger: Boolean = false, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    BaseButton(text, modifier, icon, enabled, if (danger) colors.error else colors.primary,
        if (danger) colors.onError else colors.onPrimary, onClick)
}

/** A secondary action in the soft accent color. */
@Composable
internal fun SoftButton(text: String, modifier: Modifier = Modifier, icon: ImageVector? = null, enabled: Boolean = true,
                        onClick: () -> Unit) =
    BaseButton(text, modifier, icon, enabled, MaterialTheme.colorScheme.primaryContainer,
        MaterialTheme.colorScheme.onPrimaryContainer, onClick)

/** A neutral action such as Cancel. [danger] colors only the label. */
@Composable
internal fun PlainButton(text: String, modifier: Modifier = Modifier, icon: ImageVector? = null, enabled: Boolean = true,
                         danger: Boolean = false, onClick: () -> Unit) =
    BaseButton(text, modifier, icon, enabled, MaterialTheme.colorScheme.surfaceVariant,
        if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface, onClick)

@Composable
private fun BaseButton(text: String, modifier: Modifier, icon: ImageVector?, enabled: Boolean, container: Color,
                       content: Color, onClick: () -> Unit) {
    Button(onClick, modifier.heightIn(min = 48.dp), enabled, ButtonShape,
        ButtonDefaults.buttonColors(containerColor = container, contentColor = content),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)) {
        if (icon != null) {
            Icon(icon, null, Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(text, style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center)
    }
}

/** Two or more buttons of equal width. Give each child `Modifier.weight(1f)`. */
@Composable
internal fun ButtonRow(content: @Composable RowScope.() -> Unit) =
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically, content)

internal fun actionIcon(action: String): ImageVector = when (action) {
    Action.ALLOW -> Icons.Outlined.NotificationsActive
    Action.SILENCE -> Icons.Outlined.NotificationsOff
    Action.BLOCK -> Icons.Outlined.Block
    else -> Icons.Outlined.Psychology
}

/** Tinted square with the icon of an action, used at the start of a row. */
@Composable
internal fun ActionBadge(action: String) {
    val color = actionColor(action)
    Surface(shape = RoundedCornerShape(10.dp), color = color.copy(alpha = .14f)) {
        Icon(actionIcon(action), actionName(action), Modifier.padding(6.dp).size(20.dp), tint = color)
    }
}

/** Selectable tile with an icon over the label. Tiles share a row with `Modifier.weight(1f)`. */
@Composable
internal fun ActionTile(action: String, selected: Boolean, modifier: Modifier = Modifier, enabled: Boolean = true,
                        label: String = actionName(action), onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val background by animateColorAsState(if (selected) actionColor(action) else colors.surfaceVariant, label = "action")
    Surface(shape = ButtonShape, color = background,
        contentColor = if (selected) colors.surface else colors.onSurface,
        modifier = modifier.clip(ButtonShape).selectable(selected, enabled, Role.RadioButton, onClick)) {
        Column(Modifier.fillMaxHeight().heightIn(min = 60.dp).padding(horizontal = 4.dp, vertical = 8.dp),
            Arrangement.Center, Alignment.CenterHorizontally) {
            Icon(actionIcon(action), null, Modifier.size(22.dp), tint = if (selected) colors.surface else actionColor(action))
            Text(label, Modifier.padding(top = 3.dp), style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        }
    }
}

/**
 * A dialog that rises from the bottom edge. The body scrolls, [footer] stays visible
 * unless the window is too short for it.
 * [overlay] is drawn above the bottom of the sheet, for example for a snackbar.
 */
@Composable
internal fun Sheet(title: String, onDismiss: () -> Unit, detail: String = "", closeTag: String = "sheet-close",
                   leading: @Composable (() -> Unit)? = null, footer: @Composable (ColumnScope.() -> Unit)? = null,
                   overlay: @Composable BoxScope.() -> Unit = {}, content: @Composable ColumnScope.() -> Unit) {
    Dialog(onDismiss, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        // By default a dialog window stops above the navigation bar and leaves a dark strip there.
        val view = LocalView.current
        val dark = LocalDark.current
        SideEffect {
            (view.parent as? DialogWindowProvider)?.window?.let {
                if (Build.VERSION.SDK_INT >= 30 && it.attributes.fitInsetsTypes != 0)
                    it.attributes = it.attributes.apply { fitInsetsTypes = 0 }
                // Compose limits the window to the height without system bars.
                it.setGravity(android.view.Gravity.BOTTOM)
                // imePadding already makes room for the keyboard, so Android must not also move the window.
                @Suppress("DEPRECATION")
                it.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
                it.navigationBarColor = android.graphics.Color.TRANSPARENT
                WindowCompat.getInsetsController(it, view).apply {
                    isAppearanceLightNavigationBars = !dark
                    isAppearanceLightStatusBars = false
                }
            }
        }
        val hidden = remember { Animatable(1f) }
        LaunchedEffect(Unit) { hidden.animateTo(0f, tween(200)) }
        BoxWithConstraints(Modifier.fillMaxSize().pointerInput(onDismiss) { detectTapGestures { onDismiss() } }
            .statusBarsPadding().padding(top = 24.dp).imePadding(), Alignment.BottomCenter) {
            // With the keyboard open in landscape there is no room for fixed buttons, so they scroll with the body.
            val short = maxHeight < 240.dp
            Surface(
                Modifier.fillMaxWidth().graphicsLayer {
                    alpha = 1f - hidden.value
                    translationY = size.height * .25f * hidden.value
                }.pointerInput(Unit) { detectTapGestures { } },
                shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp),
            ) {
                Box(Modifier.navigationBarsPadding()) {
                    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 16.dp)) {
                        Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                            leading?.invoke()
                            Column(Modifier.weight(1f)) {
                                Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                if (detail.isNotEmpty()) Hint(detail)
                            }
                            IconButton(onDismiss, Modifier.testTag(closeTag)) {
                                Icon(Icons.Outlined.Close, appString(R.string.close))
                            }
                        }
                        Column(Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState()),
                            Arrangement.spacedBy(8.dp)) {
                            content()
                            if (short) footer?.invoke(this)
                        }
                        if (footer != null && !short) Column(Modifier.fillMaxWidth().padding(top = 12.dp), content = footer)
                    }
                    overlay()
                }
            }
        }
    }
}

/** Status of a permission: a button to grant it, or a granted mark above a button to change it. */
@Composable
internal fun GrantState(granted: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(horizontalAlignment = Alignment.End) {
        if (granted) {
            val green = actionColor(Action.ALLOW)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Check, null, Modifier.size(18.dp), tint = green)
                Text(appString(R.string.granted), color = green, style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold)
            }
        }
        Surface(onClick = onClick, modifier = modifier, shape = RoundedCornerShape(12.dp),
            color = if (granted) colors.surfaceVariant else colors.primaryContainer,
            contentColor = if (granted) colors.onSurface else colors.onPrimaryContainer) {
            Box(Modifier.heightIn(min = 40.dp).padding(horizontal = 12.dp), Alignment.Center) {
                Text(appString(if (granted) R.string.change_permission else R.string.grant),
                    style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
            }
        }
    }
}
