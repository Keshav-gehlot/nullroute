package io.github.keshavgehlot.nullroute.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * NullRoute's colours: the ink and route-blue of the app icon on plain neutrals, so web pages are
 * the loudest thing on screen. [accent] marks what is active, [stop] only ever means "blocked" or
 * "unsafe". Private tabs swap the whole set for a plum one, so they are recognisable at a glance.
 */
@Immutable
data class Ink(
    val dark: Boolean,
    val private: Boolean,
    val background: Color,
    /** Browser bars and grouped rows. */
    val bar: Color,
    val surface: Color,
    val surfaceHigh: Color,
    val line: Color,
    val text: Color,
    val text2: Color,
    val text3: Color,
    val accent: Color,
    val onAccent: Color,
    val accentSoft: Color,
    val onAccentSoft: Color,
    val stop: Color,
    val stopSoft: Color,
    val ok: Color,
)

private val LightInk = Ink(
    dark = false, private = false,
    background = Color(0xFFFFFFFF), bar = Color(0xFFFFFFFF),
    surface = Color(0xFFF4F5F8), surfaceHigh = Color(0xFFECEEF3), line = Color(0xFFE2E5EB),
    text = Color(0xFF14171F), text2 = Color(0xFF565E6E), text3 = Color(0xFF6B7383),
    accent = Color(0xFF2F5BEA), onAccent = Color(0xFFFFFFFF),
    accentSoft = Color(0xFFE5EBFF), onAccentSoft = Color(0xFF1B3AA8),
    stop = Color(0xFFC7361E), stopSoft = Color(0xFFFDE9E5), ok = Color(0xFF13795B),
)

private val DarkInk = Ink(
    dark = true, private = false,
    background = Color(0xFF101218), bar = Color(0xFF15181F),
    surface = Color(0xFF1A1D26), surfaceHigh = Color(0xFF262A35), line = Color(0xFF2A2F3B),
    text = Color(0xFFECEEF4), text2 = Color(0xFFA6ADBC), text3 = Color(0xFF8B93A3),
    accent = Color(0xFF8FA9FF), onAccent = Color(0xFF0B1A4A),
    accentSoft = Color(0xFF222C4D), onAccentSoft = Color(0xFFCBD6FF),
    stop = Color(0xFFFF8A73), stopSoft = Color(0xFF3A211D), ok = Color(0xFF6FD3AE),
)

private val PrivateInk = Ink(
    dark = true, private = true,
    background = Color(0xFF17121F), bar = Color(0xFF1D1727),
    surface = Color(0xFF231C2E), surfaceHigh = Color(0xFF30273F), line = Color(0xFF382E48),
    text = Color(0xFFF1ECF8), text2 = Color(0xFFB9AECA), text3 = Color(0xFF9C90B0),
    accent = Color(0xFFC6A8FF), onAccent = Color(0xFF2A1259),
    accentSoft = Color(0xFF3A2B59), onAccentSoft = Color(0xFFE5D8FF),
    stop = Color(0xFFFF8A73), stopSoft = Color(0xFF3D2230), ok = Color(0xFF6FD3AE),
)

val LocalInk = staticCompositionLocalOf { LightInk }

private fun Ink.scheme() = (if (dark) darkColorScheme() else lightColorScheme()).copy(
    primary = accent, onPrimary = onAccent, primaryContainer = accentSoft, onPrimaryContainer = onAccentSoft,
    secondary = accent, onSecondary = onAccent, secondaryContainer = accentSoft, onSecondaryContainer = onAccentSoft,
    background = background, onBackground = text, surface = background, onSurface = text,
    surfaceVariant = surfaceHigh, onSurfaceVariant = text2, surfaceTint = background,
    surfaceBright = background, surfaceDim = surface, surfaceContainerLowest = background,
    surfaceContainerLow = background, surfaceContainer = surface, surfaceContainerHigh = surface,
    surfaceContainerHighest = surfaceHigh, outline = text3, outlineVariant = line,
    error = stop, onError = if (dark) Color(0xFF3B0D04) else Color.White, errorContainer = stopSoft, onErrorContainer = stop,
    inverseSurface = if (dark) Color(0xFFECEEF4) else Color(0xFF1B2333),
    inverseOnSurface = if (dark) Color(0xFF14171F) else Color(0xFFF4F5F8),
    inversePrimary = if (dark) Color(0xFF2F5BEA) else Color(0xFF9DB3FF),
)

private fun style(size: Int, line: Int, weight: FontWeight = FontWeight.Normal, spacing: Double = 0.0) = TextStyle(
    fontSize = size.sp, lineHeight = line.sp, fontWeight = weight, letterSpacing = spacing.sp,
    platformStyle = PlatformTextStyle(includeFontPadding = false),
)

private val Type = Typography(
    displayMedium = style(48, 52, FontWeight.SemiBold, -1.2),
    headlineLarge = style(32, 38, FontWeight.SemiBold, -0.6),
    headlineMedium = style(26, 32, FontWeight.SemiBold, -0.4),
    headlineSmall = style(22, 28, FontWeight.SemiBold, -0.2),
    titleLarge = style(20, 26, FontWeight.SemiBold, -0.1),
    titleMedium = style(17, 23, FontWeight.SemiBold),
    titleSmall = style(15, 20, FontWeight.SemiBold),
    bodyLarge = style(16, 23),
    bodyMedium = style(15, 21),
    bodySmall = style(13, 18),
    labelLarge = style(15, 20, FontWeight.Medium),
    labelMedium = style(13, 17, FontWeight.Medium),
    labelSmall = style(12, 15, FontWeight.Medium),
)

private val Corners = Shapes(
    extraSmall = RoundedCornerShape(8.dp), small = RoundedCornerShape(12.dp), medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp), extraLarge = RoundedCornerShape(28.dp),
)

enum class ThemeChoice(val label: String) { SYSTEM("Same as phone"), LIGHT("Light"), DARK("Dark") }

@Composable
fun NullRouteTheme(choice: ThemeChoice = ThemeChoice.SYSTEM, private: Boolean = false, content: @Composable () -> Unit) {
    val dark = when (choice) {
        ThemeChoice.SYSTEM -> isSystemInDarkTheme()
        ThemeChoice.LIGHT -> false
        ThemeChoice.DARK -> true
    }
    val ink = if (private) PrivateInk else if (dark) DarkInk else LightInk
    MaterialTheme(colorScheme = ink.scheme(), typography = Type, shapes = Corners) {
        // Text outside a Material surface falls back to LocalContentColor, which defaults to black.
        CompositionLocalProvider(LocalInk provides ink, LocalContentColor provides ink.text, content = content)
    }
}
