package com.example.ui.theme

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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R

val PlusJakartaSans = FontFamily(
    Font(R.font.plus_jakarta_sans, FontWeight.Normal),
    Font(R.font.plus_jakarta_sans, FontWeight.Medium),
    Font(R.font.plus_jakarta_sans, FontWeight.SemiBold),
    Font(R.font.plus_jakarta_sans, FontWeight.Bold),
)

val JetBrainsMono = FontFamily(
    Font(R.font.jetbrains_mono, FontWeight.Normal),
    Font(R.font.jetbrains_mono, FontWeight.Medium),
    Font(R.font.jetbrains_mono, FontWeight.Bold),
)

@Immutable
data class ScoutSemanticColors(
    val bargainBg: Color,
    val bargainFg: Color,
    val fairBg: Color,
    val fairFg: Color,
    val highBg: Color,
    val highFg: Color,
    val warmBorder: Color,
    val codeSurface: Color,
)

val LocalScoutColors = staticCompositionLocalOf {
    ScoutSemanticColors(
        bargainBg = Color(0xFFDCFCE7),
        bargainFg = Color(0xFF14532D),
        fairBg = Color(0xFFFEF3C7),
        fairFg = Color(0xFF78350F),
        highBg = Color(0xFFFFEDD5),
        highFg = Color(0xFF9A3412),
        warmBorder = Color(0xFFE2DDD3),
        codeSurface = Color(0xFFEEECE5),
    )
}

private val LightColorScheme = lightColorScheme(
    primary = Color(0xFF006B68),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFC9EFEA),
    onPrimaryContainer = Color(0xFF00201F),
    secondary = Color(0xFFD97706),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFFEF0D1),
    onSecondaryContainer = Color(0xFF3E2200),
    tertiary = Color(0xFF355C7D),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFD6E6F4),
    onTertiaryContainer = Color(0xFF0F263B),
    background = Color(0xFFF7F5F0),
    onBackground = Color(0xFF151E1E),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF151E1E),
    surfaceVariant = Color(0xFFECE9E1),
    onSurfaceVariant = Color(0xFF475454),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFBF9F5),
    surfaceContainer = Color(0xFFF2EFE8),
    surfaceContainerHigh = Color(0xFFEAE6DD),
    outline = Color(0xFF7A8685),
    outlineVariant = Color(0xFFDAD5CA),
    error = Color(0xFFC2410C),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFE4D6),
    onErrorContainer = Color(0xFF531802),
)

private val DarkColorScheme = darkColorScheme(
    primary = Color(0xFF4FD1C5),
    onPrimary = Color(0xFF003735),
    primaryContainer = Color(0xFF004F4D),
    onPrimaryContainer = Color(0xFFB4F1EB),
    secondary = Color(0xFFFBBF24),
    onSecondary = Color(0xFF3A2400),
    secondaryContainer = Color(0xFF563700),
    onSecondaryContainer = Color(0xFFFDE68A),
    tertiary = Color(0xFF93C5FD),
    onTertiary = Color(0xFF0C2A47),
    background = Color(0xFF0E1515),
    onBackground = Color(0xFFE6ECEB),
    surface = Color(0xFF151F1F),
    onSurface = Color(0xFFE6ECEB),
    surfaceVariant = Color(0xFF212E2E),
    onSurfaceVariant = Color(0xFFA8B7B6),
    surfaceContainerLowest = Color(0xFF0A1010),
    surfaceContainerLow = Color(0xFF131C1C),
    surfaceContainer = Color(0xFF192424),
    surfaceContainerHigh = Color(0xFF212E2E),
    outline = Color(0xFF6B7B7A),
    outlineVariant = Color(0xFF2E3D3D),
    error = Color(0xFFFB923C),
    onError = Color(0xFF451600),
    errorContainer = Color(0xFF692405),
    onErrorContainer = Color(0xFFFFDEC9),
)

private val LightSemanticColors = ScoutSemanticColors(
    bargainBg = Color(0xFFDDF6E5),
    bargainFg = Color(0xFF115E33),
    fairBg = Color(0xFFFEF3C7),
    fairFg = Color(0xFF854D0E),
    highBg = Color(0xFFFFE5D9),
    highFg = Color(0xFF9A3412),
    warmBorder = Color(0xFFE0DBD0),
    codeSurface = Color(0xFFEDEAE2),
)

private val DarkSemanticColors = ScoutSemanticColors(
    bargainBg = Color(0xFF123824),
    bargainFg = Color(0xFF86EFAC),
    fairBg = Color(0xFF3E2D0A),
    fairFg = Color(0xFFFDE047),
    highBg = Color(0xFF471F11),
    highFg = Color(0xFFFDBA74),
    warmBorder = Color(0xFF2B3A3A),
    codeSurface = Color(0xFF101818),
)

val ScoutTypography = Typography(
    headlineLarge = TextStyle(
        fontFamily = PlusJakartaSans,
        fontWeight = FontWeight.Bold,
        fontSize = 28.sp,
        lineHeight = 34.sp,
        letterSpacing = (-0.5).sp,
    ),
    headlineMedium = TextStyle(
        fontFamily = PlusJakartaSans,
        fontWeight = FontWeight.Bold,
        fontSize = 22.sp,
        lineHeight = 28.sp,
        letterSpacing = (-0.3).sp,
    ),
    titleLarge = TextStyle(
        fontFamily = PlusJakartaSans,
        fontWeight = FontWeight.SemiBold,
        fontSize = 18.sp,
        lineHeight = 24.sp,
    ),
    titleMedium = TextStyle(
        fontFamily = PlusJakartaSans,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 21.sp,
    ),
    titleSmall = TextStyle(
        fontFamily = PlusJakartaSans,
        fontWeight = FontWeight.Medium,
        fontSize = 13.sp,
        lineHeight = 18.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = PlusJakartaSans,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 22.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = PlusJakartaSans,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 19.sp,
    ),
    bodySmall = TextStyle(
        fontFamily = PlusJakartaSans,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = PlusJakartaSans,
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp,
        lineHeight = 18.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = JetBrainsMono,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = JetBrainsMono,
        fontWeight = FontWeight.Normal,
        fontSize = 11.sp,
        lineHeight = 14.sp,
    ),
)

val ScoutShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
)

@Composable
fun VintedScoutTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    val semantic = if (darkTheme) DarkSemanticColors else LightSemanticColors

    CompositionLocalProvider(LocalScoutColors provides semantic) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = ScoutTypography,
            shapes = ScoutShapes,
            content = content,
        )
    }
}
