package com.freemomo.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.freemomo.domain.model.AppThemeMode

@Immutable
data class FreeMomoExtendedColors(
    val headerGradientStart: Color,
    val headerGradientMid: Color,
    val headerGradientEnd: Color,
    val headerForeground: Color,
    val headerWord: Color,
    val headerDivider: Color,
    val feedbackKnown: Color,
    val feedbackVague: Color,
    val feedbackForgot: Color,
    val feedbackMastered: Color,
    val exampleHighlight: Color,
    val cardContainer: Color,
    val subtleSurface: Color,
    val isDark: Boolean
)

val LocalFreeMomoColors = staticCompositionLocalOf {
    FreeMomoExtendedColors(
        headerGradientStart = Color(0xFF5099A7),
        headerGradientMid = Color(0xFF7BBDC2),
        headerGradientEnd = Color(0xFF8BC8CA),
        headerForeground = Color(0xFF17191A),
        headerWord = Color(0xFF111314),
        headerDivider = Color.White.copy(alpha = 0.48f),
        feedbackKnown = Color(0xFF83C2AA),
        feedbackVague = Color(0xFFEB9F29),
        feedbackForgot = Color(0xFFDD663F),
        feedbackMastered = Color(0xFF36B59D),
        exampleHighlight = Color(0xFFCE6256),
        cardContainer = Color(0xFFFFFFFF),
        subtleSurface = Color(0xFFF6F7F8),
        isDark = false
    )
}

private val LightColorScheme = lightColorScheme(
    primary = Color(0xFF36B59D),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDCEFEA),
    onPrimaryContainer = Color(0xFF234D44),
    secondary = Color(0xFF83C2AA),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFD9EEE8),
    onSecondaryContainer = Color(0xFF285347),
    tertiary = Color(0xFFDD663F),
    tertiaryContainer = Color(0xFFF8E0D9),
    onTertiaryContainer = Color(0xFF7C3021),
    background = Color(0xFFF6F7F8),
    onBackground = Color(0xFF5F6264),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF5F6264),
    surfaceVariant = Color(0xFFF2F2F2),
    onSurfaceVariant = Color(0xFF929598)
)

private val DarkColorScheme = darkColorScheme(
    primary = Color(0xFF1E957D),
    onPrimary = Color(0xFF101C19),
    primaryContainer = Color(0xFF263F39),
    onPrimaryContainer = Color(0xFF9AD5C8),
    secondary = Color(0xFF83C2AA),
    onSecondary = Color(0xFF171A19),
    secondaryContainer = Color(0xFF29423B),
    onSecondaryContainer = Color(0xFFD3EEE5),
    tertiary = Color(0xFFDD663F),
    tertiaryContainer = Color(0xFF552F27),
    onTertiaryContainer = Color(0xFFFFD9CE),
    background = Color(0xFF202123),
    onBackground = Color(0xFFB8B8B8),
    surface = Color(0xFF202123),
    onSurface = Color(0xFFB8B8B8),
    surfaceVariant = Color(0xFF292A2B),
    onSurfaceVariant = Color(0xFF96989A)
)

private val FreeMomoTypography = Typography(
    displaySmall = TextStyle(
        fontSize = 36.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.2.sp
    ),
    headlineSmall = TextStyle(
        fontSize = 22.sp,
        fontWeight = FontWeight.SemiBold
    ),
    titleMedium = TextStyle(
        fontSize = 16.sp,
        fontWeight = FontWeight.SemiBold,
        lineHeight = 23.sp
    ),
    bodyLarge = TextStyle(
        fontSize = 16.sp,
        fontWeight = FontWeight.Normal,
        lineHeight = 22.sp
    ),
    bodyMedium = TextStyle(
        fontSize = 14.sp,
        fontWeight = FontWeight.Normal,
        lineHeight = 20.sp
    ),
    labelMedium = TextStyle(
        fontSize = 12.sp,
        fontWeight = FontWeight.Medium
    )
)

@Composable
fun FreeMomoTheme(
    themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    content: @Composable () -> Unit
) {
    val darkTheme = when (themeMode) {
        AppThemeMode.SYSTEM -> isSystemInDarkTheme()
        AppThemeMode.LIGHT -> false
        AppThemeMode.DARK -> true
    }

    val extended = if (darkTheme) {
        FreeMomoExtendedColors(
            headerGradientStart = Color(0xFF202123),
            headerGradientMid = Color(0xFF202123),
            headerGradientEnd = Color(0xFF202123),
            headerForeground = Color(0xFFB8B8B8),
            headerWord = Color(0xFF45AA96),
            headerDivider = Color(0xFF383A3B),
            feedbackKnown = Color(0xFF83C2AA),
            feedbackVague = Color(0xFFEB9F29),
            feedbackForgot = Color(0xFFDD663F),
            feedbackMastered = Color(0xFF1E957D),
            exampleHighlight = Color(0xFF45AA96),
            cardContainer = Color(0xFF202123),
            subtleSurface = Color(0xFF292A2B),
            isDark = true
        )
    } else {
        FreeMomoExtendedColors(
            headerGradientStart = Color(0xFF5099A7),
            headerGradientMid = Color(0xFF7BBDC2),
            headerGradientEnd = Color(0xFF8BC8CA),
            headerForeground = Color(0xFF17191A),
            headerWord = Color(0xFF111314),
            headerDivider = Color.White.copy(alpha = 0.48f),
            feedbackKnown = Color(0xFF83C2AA),
            feedbackVague = Color(0xFFEB9F29),
            feedbackForgot = Color(0xFFDD663F),
            feedbackMastered = Color(0xFF36B59D),
            exampleHighlight = Color(0xFFCE6256),
            cardContainer = Color(0xFFFFFFFF),
            subtleSurface = Color(0xFFF6F7F8),
            isDark = false
        )
    }

    CompositionLocalProvider(LocalFreeMomoColors provides extended) {
        MaterialTheme(
            colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme,
            typography = FreeMomoTypography,
            content = content
        )
    }
}
