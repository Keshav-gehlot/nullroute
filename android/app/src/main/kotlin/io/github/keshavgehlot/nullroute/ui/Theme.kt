package io.github.keshavgehlot.nullroute.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * NullRoute — "Graphite Signal" design token system.
 * Technical, precise, understated, industrial.
 * Amber is reserved selectively for primary actions, active status signals, and key metrics.
 */
@Immutable
data class NullRouteTokens(
    val isDark: Boolean,
    val background: Color,
    val surface: Color,
    val surfaceElevated: Color,
    val surfaceSubtle: Color,
    val primary: Color,
    val onPrimary: Color,
    val primaryText: Color,
    val primaryContainer: Color,
    val onPrimaryContainer: Color,
    val secondary: Color,
    val onSecondary: Color,
    val secondaryContainer: Color,
    val onSecondaryContainer: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val textDisabled: Color,
    val border: Color,
    val borderSubtle: Color,
    val divider: Color,
    val interactivePressed: Color,
    val interactiveSelected: Color,
    val disabledContainer: Color,
    val success: Color,
    val successContainer: Color,
    val onSuccessContainer: Color,
    val warning: Color,
    val warningContainer: Color,
    val onWarningContainer: Color,
    val error: Color,
    val onError: Color,
    val errorContainer: Color,
    val onErrorContainer: Color,
    val info: Color,
    val infoContainer: Color,
    val onInfoContainer: Color,
)

private val DarkTokens = NullRouteTokens(
    isDark = true,
    background = Color(0xFF111A20),
    surface = Color(0xFF1D2B32),
    surfaceElevated = Color(0xFF283840),
    surfaceSubtle = Color(0xFF162229),
    primary = Color(0xFFD1A34A),
    onPrimary = Color(0xFF111A20),
    primaryText = Color(0xFFD1A34A),
    primaryContainer = Color(0xFF3A3122),
    onPrimaryContainer = Color(0xFFF2DFB4),
    secondary = Color(0xFF719A91),
    onSecondary = Color(0xFF111A20),
    secondaryContainer = Color(0xFF233838),
    onSecondaryContainer = Color(0xFFCDE2DD),
    textPrimary = Color(0xFFE8E6DE),
    textSecondary = Color(0xFFA5B0B0),
    textMuted = Color(0xFF8B999B),
    textDisabled = Color(0xFF6E7F84),
    border = Color(0xFF35444A),
    borderSubtle = Color(0xFF26343B),
    divider = Color(0xFF2A3940),
    interactivePressed = Color(0xFF2F424B),
    interactiveSelected = Color(0xFF332D22),
    disabledContainer = Color(0xFF1A252C),
    success = Color(0xFF7AB596),
    successContainer = Color(0xFF1B332A),
    onSuccessContainer = Color(0xFFCFEADB),
    warning = Color(0xFFD9A44A),
    warningContainer = Color(0xFF3A2F1C),
    onWarningContainer = Color(0xFFF5DFB6),
    error = Color(0xFFE08275),
    onError = Color(0xFF111A20),
    errorContainer = Color(0xFF3D2322),
    onErrorContainer = Color(0xFFF5CECA),
    info = Color(0xFF7FA9BA),
    infoContainer = Color(0xFF1C303A),
    onInfoContainer = Color(0xFFCCE2EA),
)

private val LightTokens = NullRouteTokens(
    isDark = false,
    background = Color(0xFFF2F1EC),
    surface = Color(0xFFFAF9F6),
    surfaceElevated = Color(0xFFE8E7E0),
    surfaceSubtle = Color(0xFFECEBE5),
    primary = Color(0xFF8A6316),
    onPrimary = Color(0xFFFAF9F6),
    primaryText = Color(0xFF7A5610),
    primaryContainer = Color(0xFFF2E5C6),
    onPrimaryContainer = Color(0xFF473208),
    secondary = Color(0xFF3A665E),
    onSecondary = Color(0xFFFAF9F6),
    secondaryContainer = Color(0xFFD8E7E3),
    onSecondaryContainer = Color(0xFF173630),
    textPrimary = Color(0xFF162026),
    textSecondary = Color(0xFF4A595E),
    textMuted = Color(0xFF5D6C71),
    textDisabled = Color(0xFF8A9699),
    border = Color(0xFFC5C7BE),
    borderSubtle = Color(0xFFD8D9D1),
    divider = Color(0xFFD5D6CE),
    interactivePressed = Color(0xFFE0DFD7),
    interactiveSelected = Color(0xFFF2E5C6),
    disabledContainer = Color(0xFFE6E5DE),
    success = Color(0xFF2D6649),
    successContainer = Color(0xFFD6EAE0),
    onSuccessContainer = Color(0xFF133A27),
    warning = Color(0xFF8A5D12),
    warningContainer = Color(0xFFF3E4C5),
    onWarningContainer = Color(0xFF4A3106),
    error = Color(0xFFA63A2E),
    onError = Color(0xFFFAF9F6),
    errorContainer = Color(0xFFF6D9D5),
    onErrorContainer = Color(0xFF591913),
    info = Color(0xFF2D5F75),
    infoContainer = Color(0xFFD4E5ED),
    onInfoContainer = Color(0xFF143645),
)

val LocalNullRouteTokens = staticCompositionLocalOf { DarkTokens }

// Backwards-compatible aliases backed by Graphite Signal semantic tokens.
val BlockedColorLight: Color = LightTokens.error
val BlockedColorDark: Color = DarkTokens.error
val AllowedColorLight: Color = LightTokens.success
val AllowedColorDark: Color = DarkTokens.success

private fun NullRouteTokens.toMaterialScheme() = if (isDark) {
    darkColorScheme(
        primary = primary,
        onPrimary = onPrimary,
        primaryContainer = primaryContainer,
        onPrimaryContainer = onPrimaryContainer,
        secondary = secondary,
        onSecondary = onSecondary,
        secondaryContainer = secondaryContainer,
        onSecondaryContainer = onSecondaryContainer,
        tertiary = info,
        onTertiary = background,
        tertiaryContainer = warningContainer,
        onTertiaryContainer = onWarningContainer,
        background = background,
        onBackground = textPrimary,
        surface = surface,
        onSurface = textPrimary,
        surfaceVariant = surfaceElevated,
        onSurfaceVariant = textSecondary,
        surfaceContainerLowest = Color(0xFF0C1419),
        surfaceContainerLow = surfaceSubtle,
        surfaceContainer = surface,
        surfaceContainerHigh = surfaceElevated,
        surfaceContainerHighest = Color(0xFF31434C),
        outline = border,
        outlineVariant = borderSubtle,
        error = error,
        onError = onError,
        errorContainer = errorContainer,
        onErrorContainer = onErrorContainer,
    )
} else {
    lightColorScheme(
        primary = primary,
        onPrimary = onPrimary,
        primaryContainer = primaryContainer,
        onPrimaryContainer = onPrimaryContainer,
        secondary = secondary,
        onSecondary = onSecondary,
        secondaryContainer = secondaryContainer,
        onSecondaryContainer = onSecondaryContainer,
        tertiary = info,
        onTertiary = surface,
        tertiaryContainer = warningContainer,
        onTertiaryContainer = onWarningContainer,
        background = background,
        onBackground = textPrimary,
        surface = surface,
        onSurface = textPrimary,
        surfaceVariant = surfaceElevated,
        onSurfaceVariant = textSecondary,
        surfaceContainerLowest = Color(0xFFFFFFFF),
        surfaceContainerLow = Color(0xFFF6F5F1),
        surfaceContainer = surfaceSubtle,
        surfaceContainerHigh = surfaceElevated,
        surfaceContainerHighest = Color(0xFFDCDCD4),
        outline = border,
        outlineVariant = borderSubtle,
        error = error,
        onError = onError,
        errorContainer = errorContainer,
        onErrorContainer = onErrorContainer,
    )
}

// Industrial, crisp geometry: restrained corners instead of pill blobs.
private val IndustrialShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(6.dp),
    medium = RoundedCornerShape(10.dp),
    large = RoundedCornerShape(12.dp),
    extraLarge = RoundedCornerShape(14.dp),
)

private val Base = Typography()

// Tight, engineered hierarchy carrying personality through weight and spacing.
private val IndustrialType = Base.copy(
    displayMedium = Base.displayMedium.copy(fontWeight = FontWeight.Bold, letterSpacing = (-1.2).sp),
    headlineMedium = Base.headlineMedium.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
    headlineSmall = Base.headlineSmall.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp),
    titleLarge = Base.titleLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.1).sp),
    titleMedium = Base.titleMedium.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
    titleSmall = Base.titleSmall.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.2.sp),
    labelLarge = Base.labelLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.2.sp),
    labelMedium = Base.labelMedium.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.35.sp),
    labelSmall = Base.labelSmall.copy(fontWeight = FontWeight.Medium, letterSpacing = 0.5.sp),
)

@Composable
fun NullRouteTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val tokens = if (darkTheme) DarkTokens else LightTokens
    CompositionLocalProvider(LocalNullRouteTokens provides tokens) {
        MaterialTheme(
            colorScheme = tokens.toMaterialScheme(),
            shapes = IndustrialShapes,
            typography = IndustrialType,
            content = content,
        )
    }
}
