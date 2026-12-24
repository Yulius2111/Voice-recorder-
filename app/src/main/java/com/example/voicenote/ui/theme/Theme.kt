package com.example.voicenote.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val RecordingRed = Color(0xFFE53935)
val RecordingRedDark = Color(0xFFFF5252)
val SuccessGreen = Color(0xFF1B8A5A)
val SuccessGreenContainer = Color(0xFFD6F5E7)
val WarningAmber = Color(0xFFB45309)
val WarningAmberContainer = Color(0xFFFEF3C7)

private val LightColors = lightColorScheme(
    primary = Color(0xFF3949AB),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFE0E4FF),
    onPrimaryContainer = Color(0xFF0A165E),
    secondary = Color(0xFF00796B),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFC2F0E8),
    onSecondaryContainer = Color(0xFF00201C),
    tertiary = Color(0xFF6D4C9E),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFEDE0FF),
    onTertiaryContainer = Color(0xFF260059),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    background = Color(0xFFF6F7FB),
    onBackground = Color(0xFF171B26),
    surface = Color(0xFFF6F7FB),
    onSurface = Color(0xFF171B26),
    surfaceVariant = Color(0xFFE4E7F2),
    onSurfaceVariant = Color(0xFF454B5E),
    outline = Color(0xFF747B91),
    outlineVariant = Color(0xFFC8CEDF),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFDFDFF),
    surfaceContainer = Color(0xFFF0F2FA),
    surfaceContainerHigh = Color(0xFFE8ECF7),
    surfaceContainerHighest = Color(0xFFDFE4F2)
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFB6C2FF),
    onPrimary = Color(0xFF102070),
    primaryContainer = Color(0xFF283593),
    onPrimaryContainer = Color(0xFFE0E4FF),
    secondary = Color(0xFF7AD8C9),
    onSecondary = Color(0xFF003730),
    secondaryContainer = Color(0xFF005047),
    onSecondaryContainer = Color(0xFFC2F0E8),
    tertiary = Color(0xFFD5BAFF),
    onTertiary = Color(0xFF3E1B70),
    tertiaryContainer = Color(0xFF553488),
    onTertiaryContainer = Color(0xFFEDE0FF),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF0F121A),
    onBackground = Color(0xFFE2E6F2),
    surface = Color(0xFF0F121A),
    onSurface = Color(0xFFE2E6F2),
    surfaceVariant = Color(0xFF232838),
    onSurfaceVariant = Color(0xFFB4BBD0),
    outline = Color(0xFF8189A2),
    outlineVariant = Color(0xFF394056),
    surfaceContainerLowest = Color(0xFF0A0D14),
    surfaceContainerLow = Color(0xFF151924),
    surfaceContainer = Color(0xFF1B202E),
    surfaceContainerHigh = Color(0xFF242A3B),
    surfaceContainerHighest = Color(0xFF2E354A)
)

private val AppTypography = Typography(
    displayLarge = TextStyle(
        fontSize = 56.sp,
        lineHeight = 64.sp,
        fontWeight = FontWeight.Light,
        letterSpacing = (-1.5).sp,
        fontFeatureSettings = "tnum"
    ),
    headlineMedium = TextStyle(
        fontSize = 26.sp,
        lineHeight = 32.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.2).sp
    ),
    titleLarge = TextStyle(
        fontSize = 20.sp,
        lineHeight = 26.sp,
        fontWeight = FontWeight.SemiBold
    ),
    titleMedium = TextStyle(
        fontSize = 16.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.SemiBold
    ),
    titleSmall = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.SemiBold
    ),
    bodyLarge = TextStyle(
        fontSize = 15.sp,
        lineHeight = 22.sp
    ),
    bodyMedium = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    bodySmall = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp
    ),
    labelLarge = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.Medium
    ),
    labelMedium = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Medium
    ),
    labelSmall = TextStyle(
        fontSize = 11.sp,
        lineHeight = 14.sp,
        fontWeight = FontWeight.Medium
    )
)

private val AppShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun VoiceNote2Theme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val ctx = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        }
        darkTheme -> DarkColors
        else -> LightColors
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = AppTypography,
        shapes = AppShapes,
        content = content
    )
}
