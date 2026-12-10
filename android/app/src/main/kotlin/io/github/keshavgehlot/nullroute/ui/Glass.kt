package io.github.keshavgehlot.nullroute.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeChild

/** Space the floating nav bar takes at the bottom; scrolling screens pad their last item by this. */
val LocalNavClearance = compositionLocalOf { 0.dp }

/**
 * Liquid glass for the one floating surface (the nav bar): frosted backdrop via Haze
 * (real blur on API 31+, tinted scrim below), a diagonal sheen, and a specular rim that is
 * bright top-left and fades bottom-right. Tint stays ≥ 60% so labels keep contrast over
 * whatever scrolls underneath.
 */
@Composable
fun Modifier.liquidGlass(state: HazeState, shape: Shape, base: Color): Modifier {
    val dark = isSystemInDarkTheme()
    val rimHi = Color.White.copy(alpha = if (dark) 0.28f else 0.85f)
    val rimLo = Color.White.copy(alpha = if (dark) 0.06f else 0.25f)
    val sheen = Color.White.copy(alpha = if (dark) 0.07f else 0.22f)
    return this
        .clip(shape)
        .hazeChild(
            state,
            HazeStyle(
                backgroundColor = base,
                tint = HazeTint(base.copy(alpha = if (dark) 0.62f else 0.66f)),
                blurRadius = 22.dp,
                noiseFactor = 0.04f,
                fallbackTint = HazeTint(base.copy(alpha = 0.94f)),
            ),
        )
        .drawWithContent {
            drawRect(Brush.linearGradient(listOf(sheen, Color.Transparent), Offset.Zero, Offset(size.width * 0.6f, size.height)))
            drawContent()
            val outline = shape.createOutline(size, layoutDirection, this)
            drawOutline(
                outline,
                Brush.linearGradient(listOf(rimHi, rimLo, rimHi.copy(alpha = rimHi.alpha * 0.4f)), Offset.Zero, Offset(size.width, size.height)),
                style = Stroke(width = 1.dp.toPx()),
            )
        }
}

val NavBarHeight: Dp = 68.dp
