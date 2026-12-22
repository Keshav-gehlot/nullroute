package io.github.keshavgehlot.nullroute.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Same tokens as the browser extension so the products read as one family.
private val Route = Color(0xFF2F5BEA)
private val RouteDark = Color(0xFF7B9BFF)
private val Ink = Color(0xFF151C2A)
private val Paper = Color(0xFFEDF1F7)
private val Signal = Color(0xFFB7790A)
private val SignalDark = Color(0xFFF2BD4B)

val BlockedColorLight = Color(0xFFB42318)
val BlockedColorDark = Color(0xFFFF8A80)
val AllowedColorLight = Color(0xFF0E7A4B)
val AllowedColorDark = Color(0xFF5AD9A0)

private val Light = lightColorScheme(
    primary = Route,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDBE5FF),
    onPrimaryContainer = Color(0xFF10225C),
    secondary = Color(0xFF4F5B73),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFDDE3EF),
    onSecondaryContainer = Ink,
    tertiary = Signal,
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFDF0D2),
    onTertiaryContainer = Color(0xFF4A3104),
    background = Paper,
    onBackground = Ink,
    surface = Color.White,
    onSurface = Ink,
    surfaceVariant = Color(0xFFE3E8F1),
    onSurfaceVariant = Color(0xFF556075),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF7F9FC),
    surfaceContainer = Color(0xFFF1F4F9),
    surfaceContainerHigh = Color(0xFFE8ECF4),
    surfaceContainerHighest = Color(0xFFDFE4EE),
    outline = Color(0xFFC9D1DE),
    outlineVariant = Color(0xFFDCE2EC),
    error = BlockedColorLight,
    errorContainer = Color(0xFFFEE4E2),
    onErrorContainer = Color(0xFF7A1810),
)

private val Dark = darkColorScheme(
    primary = RouteDark,
    onPrimary = Color(0xFF08143A),
    primaryContainer = Color(0xFF1E2F63),
    onPrimaryContainer = Color(0xFFE3EAFF),
    secondary = Color(0xFFA0AEC8),
    onSecondary = Color(0xFF172133),
    secondaryContainer = Color(0xFF243047),
    onSecondaryContainer = Color(0xFFDCE3F0),
    tertiary = SignalDark,
    onTertiary = Color(0xFF3E2900),
    tertiaryContainer = Color(0xFF3B2E12),
    onTertiaryContainer = Color(0xFFFCE2AC),
    background = Color(0xFF0D121E),
    onBackground = Color(0xFFE8EDF6),
    surface = Color(0xFF151C2C),
    onSurface = Color(0xFFE8EDF6),
    surfaceVariant = Color(0xFF20293D),
    onSurfaceVariant = Color(0xFF9AA6BE),
    surfaceContainerLowest = Color(0xFF090D16),
    surfaceContainerLow = Color(0xFF131A29),
    surfaceContainer = Color(0xFF182032),
    surfaceContainerHigh = Color(0xFF20293E),
    surfaceContainerHighest = Color(0xFF2A344D),
    outline = Color(0xFF3A4660),
    outlineVariant = Color(0xFF263047),
    error = BlockedColorDark,
    errorContainer = Color(0xFF4A1D1B),
    onErrorContainer = Color(0xFFFFDAD6),
)

// Material 3 Expressive leans on bigger, softer containers; the hero card uses extraLarge.
private val ExpressiveShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(26.dp),
    extraLarge = RoundedCornerShape(34.dp),
)

private val Base = Typography()

// Weight and size carry hierarchy, not colour: heavy headlines, quiet body.
private val ExpressiveType = Base.copy(
    displayMedium = Base.displayMedium.copy(fontWeight = FontWeight.Black, letterSpacing = (-1.8).sp),
    headlineMedium = Base.headlineMedium.copy(fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.6).sp),
    headlineSmall = Base.headlineSmall.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp),
    titleLarge = Base.titleLarge.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.2).sp),
    titleMedium = Base.titleMedium.copy(fontWeight = FontWeight.SemiBold),
    titleSmall = Base.titleSmall.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.1.sp),
    labelLarge = Base.labelLarge.copy(fontWeight = FontWeight.SemiBold),
    labelMedium = Base.labelMedium.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.25.sp),
    labelSmall = Base.labelSmall.copy(fontWeight = FontWeight.Medium, letterSpacing = 0.35.sp),
)

@Composable
fun NullRouteTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) Dark else Light,
        shapes = ExpressiveShapes,
        typography = ExpressiveType,
        content = content,
    )
}
