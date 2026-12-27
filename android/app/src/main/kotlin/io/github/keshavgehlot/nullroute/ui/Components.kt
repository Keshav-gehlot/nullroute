package io.github.keshavgehlot.nullroute.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.keshavgehlot.nullroute.browser.siteWord
import kotlinx.coroutines.delay
import kotlin.math.abs

/** The app icon's null sign: a ring with a slash. [route] adds the line that ends in it. */
@Composable
fun NullMark(modifier: Modifier = Modifier, size: Dp = 22.dp, color: Color = LocalInk.current.text, on: Boolean = true) {
    Canvas(modifier.size(size)) {
        val w = this.size.minDimension
        val stroke = w * 0.115f
        val r = w * 0.36f
        val c = Offset(w / 2, w / 2)
        val tint = if (on) color else color.copy(alpha = 0.45f)
        drawCircle(tint, r, c, style = Stroke(stroke))
        val d = r * 0.70f
        if (on) drawLine(tint, Offset(c.x - d, c.y + d), Offset(c.x + d, c.y - d), stroke, StrokeCap.Round)
    }
}

/**
 * The app icon at full width: a route comes in from the edge of the screen and ends in the null
 * ring. A few packets travel it when the page opens, then it rests.
 */
@Composable
fun RouteLine(modifier: Modifier, key: Any = Unit, top: Dp = 0.dp) {
    val ink = LocalInk.current
    val travel = remember(key) { Animatable(0f) }
    LaunchedEffect(key) {
        delay(250)
        travel.animateTo(1f, tween(2600, easing = LinearEasing))
    }
    Canvas(modifier.clearAndSetSemantics { }) {
        val room = size.height - top.toPx()
        val r = (room * 0.40f).coerceAtMost(76.dp.toPx())
        val w = r * 0.29f
        val c = Offset(size.width - 28.dp.toPx() - r - w / 2, top.toPx() + room / 2)
        val end = c.x - r
        drawLine(ink.accent, Offset(-w, c.y), Offset(end, c.y), w, StrokeCap.Butt)
        // Packets: gaps in the line that run into the ring and are gone.
        val gap = w * 0.9f
        for (i in 0 until 4) {
            val p = travel.value * 1.45f - i * 0.15f
            if (p <= 0f || p >= 1f) continue
            val x = end * FastOutSlowInEasing.transform(p)
            drawLine(ink.background, Offset(x - gap, c.y), Offset((x + gap).coerceAtMost(end), c.y), w + 1f, StrokeCap.Butt)
        }
        drawCircle(ink.background, r, c)
        drawCircle(ink.text, r, c, style = Stroke(w))
        val d = r * 0.70f
        drawLine(ink.text, Offset(c.x - d, c.y + d), Offset(c.x + d, c.y - d), w, StrokeCap.Butt)
    }
}

/** [rest] sits at the bottom, near the thumb; [hero] takes whatever room is left. Scrolls when there isn't any. */
@Composable
fun HeroOver(least: Dp, modifier: Modifier = Modifier, hero: @Composable () -> Unit, rest: @Composable () -> Unit) = BoxWithConstraints(modifier) {
    val screen = constraints.maxHeight
    Layout({ hero(); rest() }, Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) { (h, r), c ->
        val low = r.measure(c.copy(minHeight = 0))
        val tall = (screen - low.height).coerceAtLeast(least.roundToPx())
        val top = h.measure(Constraints.fixed(c.maxWidth, tall))
        layout(c.maxWidth, tall + low.height) { top.place(0, 0); low.place(0, tall) }
    }
}

/** 48 dp touch target around a 24 dp icon. */
@Composable
fun TapIcon(
    icon: ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tint: Color = LocalInk.current.text,
    size: Dp = 48.dp,
    iconSize: Dp = 23.dp,
    onClick: () -> Unit,
) {
    Box(
        modifier.size(size).clip(CircleShape).clickable(enabled = enabled, role = Role.Button, onClickLabel = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(iconSize).alpha(if (enabled) 1f else 0.32f))
    }
}

private val TileHues = listOf(
    0xFF2F5BEA, 0xFF0E7C66, 0xFFB4441F, 0xFF7A3FB8, 0xFF0B6E99, 0xFFA8326B, 0xFF5B6B1E, 0xFF8A5A12,
).map { Color(it) }

/** A site's own icon once we have seen it, otherwise its first letter on a colour derived from the name. */
@Composable
fun SiteIcon(icon: ImageBitmap?, host: String, size: Dp = 20.dp, modifier: Modifier = Modifier) {
    if (icon != null) {
        Image(icon, contentDescription = null, modifier = modifier.size(size).clip(RoundedCornerShape(size / 5)))
        return
    }
    val name = if ('.' in host) siteWord(host) else host
    val hue = TileHues[abs(name.hashCode() % TileHues.size)]
    Box(
        modifier.size(size).clip(RoundedCornerShape(size / 3.6f)).background(hue),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            (name.firstOrNull { it.isLetterOrDigit() } ?: '·').uppercase(),
            color = Color.White, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
            fontSize = (size.value * 0.52f).sp, lineHeight = (size.value * 0.6f).sp,
        )
    }
}

// ---- Full-screen pages reached from the menu ---------------------------------------------------

@Composable
fun PageHeader(title: String, onBack: () -> Unit, actions: @Composable RowScope.() -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().statusBarsPadding().padding(start = 4.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TapIcon(Ic.Back, "Back", onClick = onBack)
        Text(
            title, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(start = 4.dp).semantics { heading() },
        )
        actions()
    }
}

/** Header + scrolling content, padded for the system bars. */
@Composable
fun Page(title: String, onBack: () -> Unit, actions: @Composable RowScope.() -> Unit = {}, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize().background(LocalInk.current.background)) {
        PageHeader(title, onBack, actions)
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).navigationBarsPadding(),
        ) {
            content()
            Spacer(Modifier.size(24.dp))
        }
    }
}

/** Rows that belong together share one rounded surface; the title sits above it. */
@Composable
fun Group(title: String? = null, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    if (title != null) {
        Text(
            title, style = MaterialTheme.typography.labelMedium, color = LocalInk.current.text2,
            modifier = Modifier.padding(start = 16.dp, top = 22.dp, bottom = 8.dp).semantics { heading() },
        )
    }
    Surface(shape = MaterialTheme.shapes.large, color = LocalInk.current.surface, contentColor = LocalInk.current.text, modifier = modifier.fillMaxWidth()) {
        Column(Modifier.padding(vertical = 4.dp), content = content)
    }
}

@Composable
fun GroupLine(inset: Dp = 16.dp) = HorizontalDivider(Modifier.padding(start = inset), color = LocalInk.current.line)

@Composable
fun ItemRow(
    title: String,
    modifier: Modifier = Modifier,
    body: String? = null,
    icon: ImageVector? = null,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    tint: Color = LocalInk.current.text,
    maxBodyLines: Int = 4,
    onClick: (() -> Unit)? = null,
) {
    val ink = LocalInk.current
    Row(
        modifier.fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(16.dp))
        } else if (leading != null) {
            leading()
            Spacer(Modifier.width(14.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = tint, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (!body.isNullOrEmpty()) {
                Text(body, style = MaterialTheme.typography.bodySmall, color = ink.text2, maxLines = maxBodyLines, overflow = TextOverflow.Ellipsis)
            }
        }
        if (trailing != null) {
            Spacer(Modifier.width(12.dp))
            trailing()
        }
    }
}

@Composable
fun Chevron() = Icon(Ic.Right, contentDescription = null, tint = LocalInk.current.text3, modifier = Modifier.size(18.dp))

@Composable
fun InkSwitch(checked: Boolean, onChange: ((Boolean) -> Unit)?, enabled: Boolean = true) {
    val ink = LocalInk.current
    Switch(
        checked, onChange, enabled = enabled,
        colors = SwitchDefaults.colors(
            checkedTrackColor = ink.accent, checkedThumbColor = ink.onAccent,
            uncheckedTrackColor = ink.surfaceHigh, uncheckedThumbColor = ink.text3, uncheckedBorderColor = ink.text3,
        ),
    )
}

/** The whole row toggles, and reads to TalkBack as one switch. */
@Composable
fun SwitchRow(
    title: String,
    checked: Boolean,
    body: String? = null,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    onChange: (Boolean) -> Unit,
) {
    ItemRow(
        title, body = body, icon = icon,
        modifier = Modifier.toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onChange).alpha(if (enabled) 1f else 0.5f),
        trailing = { InkSwitch(checked, null, enabled) },
    )
}

@Composable
fun ChoiceRow(title: String, selected: Boolean, body: String? = null, onClick: () -> Unit) {
    ItemRow(
        title, body = body,
        modifier = Modifier.selectable(selected, role = Role.RadioButton, onClick = onClick),
        trailing = { RadioButton(selected, onClick = null) },
    )
}

/** Two or three mutually exclusive views, sized for a thumb. */
@Composable
fun Segments(options: List<String>, selected: Int, modifier: Modifier = Modifier, onSelect: (Int) -> Unit) {
    val ink = LocalInk.current
    Row(modifier.clip(CircleShape).background(ink.surfaceHigh).padding(4.dp)) {
        options.forEachIndexed { i, label ->
            val on = i == selected
            val bg by animateColorAsState(if (on) (if (ink.dark) lerp(ink.surfaceHigh, ink.text, 0.16f) else ink.background) else Color.Transparent, label = "seg")
            Box(
                Modifier.weight(1f).clip(CircleShape).background(bg)
                    .selectable(on, role = Role.Tab, onClick = { onSelect(i) }).heightIn(min = 40.dp).padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, style = MaterialTheme.typography.labelLarge, color = if (on) ink.text else ink.text2, maxLines = 1)
            }
        }
    }
}

@Composable
fun Chip(label: String, selected: Boolean = false, icon: ImageVector? = null, onClick: () -> Unit) {
    val ink = LocalInk.current
    Row(
        Modifier.clip(CircleShape).background(if (selected) ink.accentSoft else ink.surfaceHigh)
            .selectable(selected, role = Role.Button, onClick = onClick).heightIn(min = 40.dp).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val fg = if (selected) ink.onAccentSoft else ink.text
        if (icon != null) Icon(icon, null, tint = fg, modifier = Modifier.size(17.dp))
        Text(label, style = MaterialTheme.typography.labelLarge, color = fg, maxLines = 1)
    }
}

@Composable
fun EmptyState(icon: ImageVector, title: String, body: String, modifier: Modifier = Modifier) {
    val ink = LocalInk.current
    Column(
        modifier.fillMaxWidth().padding(horizontal = 40.dp, vertical = 56.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(icon, contentDescription = null, tint = ink.text3, modifier = Modifier.size(34.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Text(body, style = MaterialTheme.typography.bodyMedium, color = ink.text2, textAlign = TextAlign.Center)
    }
}

@Composable
fun BigButton(label: String, modifier: Modifier = Modifier, soft: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    val ink = LocalInk.current
    Box(
        modifier.clip(CircleShape).background(if (soft || !enabled) ink.surfaceHigh else ink.accent)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick).heightIn(min = 52.dp).padding(horizontal = 24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = MaterialTheme.typography.titleSmall, color = if (!enabled) ink.text3 else if (soft) ink.text else ink.onAccent)
    }
}

internal val SafeInsets @Composable get() = WindowInsets.safeDrawing
internal val NavInsets @Composable get() = WindowInsets.navigationBars

@Composable
fun Modifier.safePadding(): Modifier = windowInsetsPadding(WindowInsets.safeDrawing)
