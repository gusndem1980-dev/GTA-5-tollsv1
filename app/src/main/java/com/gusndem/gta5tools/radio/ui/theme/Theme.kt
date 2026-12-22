package com.gusndem.gta5tools.radio.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val DarkConsoleScheme = darkColorScheme(
    primary = SignalAmber,
    onPrimary = OnSignalAmber,
    primaryContainer = SignalAmberContainer,
    onPrimaryContainer = OnSignalAmberContainer,
    secondary = BroadcastCyan,
    onSecondary = OnBroadcastCyan,
    secondaryContainer = BroadcastCyanContainer,
    onSecondaryContainer = OnBroadcastCyanContainer,
    tertiary = SignalEmerald,
    onTertiary = Color(0xFF002411),
    tertiaryContainer = SignalEmeraldContainer,
    onTertiaryContainer = OnSignalEmeraldContainer,
    error = ClipCoral,
    onError = OnClipCoral,
    errorContainer = ClipCoralContainer,
    onErrorContainer = OnClipCoralContainer,
    background = ObsidianBg,
    onBackground = TextPrimaryDark,
    surface = ConsoleSurface,
    onSurface = TextPrimaryDark,
    surfaceVariant = ConsoleSurfaceVariant,
    onSurfaceVariant = TextSecondaryDark,
    surfaceContainerLowest = ObsidianBg,
    surfaceContainerLow = ConsoleSurface,
    surfaceContainer = ConsoleSurfaceVariant,
    surfaceContainerHigh = ConsoleSurfaceHigh,
    surfaceContainerHighest = Color(0xFF2B3748),
    outline = ConsoleOutline,
    outlineVariant = ConsoleOutlineVariant
)

private val LightConsoleScheme = lightColorScheme(
    primary = AmberLight,
    onPrimary = Color.White,
    primaryContainer = AmberLightContainer,
    onPrimaryContainer = OnAmberLightContainer,
    secondary = CyanLight,
    onSecondary = Color.White,
    secondaryContainer = CyanLightContainer,
    onSecondaryContainer = OnCyanLightContainer,
    tertiary = EmeraldLight,
    onTertiary = Color.White,
    tertiaryContainer = EmeraldLightContainer,
    onTertiaryContainer = OnEmeraldLightContainer,
    error = CoralLight,
    onError = Color.White,
    errorContainer = CoralLightContainer,
    onErrorContainer = OnCoralLightContainer,
    background = DaylightBg,
    onBackground = TextPrimaryLight,
    surface = DaylightSurface,
    onSurface = TextPrimaryLight,
    surfaceVariant = DaylightSurfaceVariant,
    onSurfaceVariant = TextSecondaryLight,
    surfaceContainerLowest = DaylightBg,
    surfaceContainerLow = DaylightSurface,
    surfaceContainer = DaylightSurfaceVariant,
    surfaceContainerHigh = DaylightSurfaceHigh,
    surfaceContainerHighest = Color(0xFFD0DAE5),
    outline = DaylightOutline,
    outlineVariant = DaylightOutlineVariant
)

val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

data class ConsoleExtraColors(
    val success: Color,
    val successContainer: Color,
    val onSuccessContainer: Color,
    val isDark: Boolean
)

val LocalConsoleExtras = staticCompositionLocalOf {
    ConsoleExtraColors(
        success = SignalEmerald,
        successContainer = SignalEmeraldContainer,
        onSuccessContainer = OnSignalEmeraldContainer,
        isDark = true
    )
}

@Composable
fun FuzzyRadioTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkConsoleScheme else LightConsoleScheme
    val extras = if (darkTheme) {
        ConsoleExtraColors(
            success = SignalEmerald,
            successContainer = SignalEmeraldContainer,
            onSuccessContainer = OnSignalEmeraldContainer,
            isDark = true
        )
    } else {
        ConsoleExtraColors(
            success = EmeraldLight,
            successContainer = EmeraldLightContainer,
            onSuccessContainer = OnEmeraldLightContainer,
            isDark = false
        )
    }

    CompositionLocalProvider(LocalConsoleExtras provides extras) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = AppTypography,
            shapes = AppShapes,
            content = content
        )
    }
}
