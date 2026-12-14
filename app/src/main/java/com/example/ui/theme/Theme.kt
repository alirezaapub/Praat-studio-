package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

@Immutable
data class AcousticSignalColors(
    val waveform: Color,
    val pitch: Color,
    val formant: Color,
    val intensity: Color,
    val pulse: Color,
    val tierAccent: Color,
    val selectionFill: Color,
    val canvasBg: Color,
    val gridLine: Color
)

val DarkAcousticSignals = AcousticSignalColors(
    waveform = ElectricCyan,
    pitch = Color(0xFF60A5FA),
    formant = AmberFormant,
    intensity = EmeraldIntensity,
    pulse = CrimsonPulse,
    tierAccent = VioletTier,
    selectionFill = ElectricCyan.copy(alpha = 0.16f),
    canvasBg = Color(0xFF070A10),
    gridLine = Color(0xFF1E293B)
)

val LightAcousticSignals = AcousticSignalColors(
    waveform = LabCobalt,
    pitch = Color(0xFF1D4ED8),
    formant = LabCrimson,
    intensity = LabEmerald,
    pulse = LabViolet,
    tierAccent = LabAmber,
    selectionFill = LabCobalt.copy(alpha = 0.14f),
    canvasBg = Color(0xFFFFFFFF),
    gridLine = Color(0xFFE2E8F0)
)

val LocalAcousticSignals = staticCompositionLocalOf { DarkAcousticSignals }

private val PraatDarkColorScheme = darkColorScheme(
    primary = ElectricCyan,
    onPrimary = Color(0xFF051824),
    primaryContainer = DeepCyanContainer,
    onPrimaryContainer = Color(0xFFBAE6FD),
    secondary = AmberFormant,
    onSecondary = Color(0xFF291400),
    secondaryContainer = DeepAmberContainer,
    onSecondaryContainer = Color(0xFFFDE68A),
    tertiary = EmeraldIntensity,
    onTertiary = Color(0xFF022C22),
    tertiaryContainer = DeepEmeraldContainer,
    onTertiaryContainer = Color(0xFFA7F3D0),
    error = CrimsonPulse,
    onError = Color.White,
    background = ObsidianCanvas,
    onBackground = TextPrimaryDark,
    surface = SlateSurface,
    onSurface = TextPrimaryDark,
    surfaceVariant = SlateElevated,
    onSurfaceVariant = TextSecondaryDark,
    outline = SlateBorder,
    outlineVariant = Color(0xFF1E2736)
)

private val PraatLightColorScheme = lightColorScheme(
    primary = LabCobalt,
    onPrimary = Color.White,
    primaryContainer = LabCobaltContainer,
    onPrimaryContainer = Color(0xFF075985),
    secondary = LabAmber,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFFEF3C7),
    onSecondaryContainer = Color(0xFF78350F),
    tertiary = LabEmerald,
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFD1FAE5),
    onTertiaryContainer = Color(0xFF065F46),
    error = LabCrimson,
    onError = Color.White,
    background = LabPaper,
    onBackground = TextPrimaryLight,
    surface = LabSurface,
    onSurface = TextPrimaryLight,
    surfaceVariant = LabSurfaceAlt,
    onSurfaceVariant = TextSecondaryLight,
    outline = LabBorder,
    outlineVariant = Color(0xFFE2E8F0)
)

@Composable
fun PraatStudioTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) PraatDarkColorScheme else PraatLightColorScheme
    val signalColors = if (darkTheme) DarkAcousticSignals else LightAcousticSignals
    CompositionLocalProvider(LocalAcousticSignals provides signalColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            content = content
        )
    }
}
