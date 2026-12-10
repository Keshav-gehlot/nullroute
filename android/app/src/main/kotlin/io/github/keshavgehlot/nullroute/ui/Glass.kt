package io.github.keshavgehlot.nullroute.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.glass.GlassStyle
import dev.chrisbanes.haze.glass.hazeGlass

/** Space the floating nav bar takes at the bottom; scrolling screens pad their last item by this. */
val LocalNavClearance = compositionLocalOf { 0.dp }

/**
 * Liquid glass for the one floating surface (the nav bar), via Haze Glass: the rim refracts what
 * scrolls underneath while the centre stays flat and lightly frosted, with a specular rim. Older
 * Android versions get a near-opaque tinted fallback, so labels keep their contrast.
 */
@Composable
fun Modifier.liquidGlass(state: HazeState, shape: RoundedCornerShape, base: Color): Modifier {
    val dark = isSystemInDarkTheme()
    val style = remember(shape, base, dark) {
        GlassStyle.regular.then {
            shape(shape)
            tint(base.copy(alpha = if (dark) 0.30f else 0.26f))
            fallbackColor(base.copy(alpha = 0.94f))
        }
    }
    return hazeGlass(input = HazeInput.Sources(state), style = style)
}

val NavBarHeight: Dp = 68.dp
