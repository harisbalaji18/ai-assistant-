package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

enum class ThemeMode(val label: String) {
    SYSTEM("System"),
    LIGHT("Light"),
    DARK("Dark");

    companion object {
        fun fromWireName(raw: String?): ThemeMode =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: SYSTEM
    }
}

private val VoxaLightColorScheme = lightColorScheme(
    primary = SkyCobaltPrimary,
    onPrimary = OnSkyCobalt,
    primaryContainer = SkyIceContainer,
    onPrimaryContainer = OnSkyIceContainer,
    secondary = BotanicalTealSecondary,
    onSecondary = OnBotanicalTeal,
    secondaryContainer = SoftMintContainer,
    onSecondaryContainer = OnSoftMintContainer,
    tertiary = SunlitCoralTertiary,
    onTertiary = OnSunlitCoral,
    tertiaryContainer = PeachMistContainer,
    onTertiaryContainer = OnPeachMistContainer,
    background = PorcelainBackground,
    onBackground = DeepSlateInk,
    surface = PorcelainSurface,
    onSurface = DeepSlateInk,
    surfaceVariant = SoftCloudVariant,
    onSurfaceVariant = MutedSlateText,
    outline = SoftBorderOutline,
    outlineVariant = HairlineOutline,
    surfaceContainerLowest = PureWhiteContainerLowest,
    surfaceContainerLow = CloudContainerLow,
    surfaceContainer = MistContainer,
    surfaceContainerHigh = MistContainerHigh,
    surfaceContainerHighest = MistContainerHighest,
    error = SoftErrorLight,
    onError = OnSoftErrorLight,
    errorContainer = SoftErrorContainer,
    onErrorContainer = OnSoftErrorContainer,
    scrim = ScrimLight,
    inverseSurface = InverseSurfaceLight,
    inverseOnSurface = InverseOnSurfaceLight
)

private val VoxaDarkColorScheme = darkColorScheme(
    primary = SkyCobaltPrimaryDark,
    onPrimary = OnSkyCobaltDark,
    primaryContainer = SkyIceContainerDark,
    onPrimaryContainer = OnSkyIceContainerDark,
    secondary = BotanicalTealSecondaryDark,
    onSecondary = OnBotanicalTealDark,
    secondaryContainer = SoftMintContainerDark,
    onSecondaryContainer = OnSoftMintContainerDark,
    tertiary = SunlitCoralTertiaryDark,
    onTertiary = OnSunlitCoralDark,
    tertiaryContainer = PeachMistContainerDark,
    onTertiaryContainer = OnPeachMistContainerDark,
    background = ObsidianBackgroundDark,
    onBackground = CrispIceInkDark,
    surface = ObsidianSurfaceDark,
    onSurface = CrispIceInkDark,
    surfaceVariant = SlateVariantDark,
    onSurfaceVariant = MutedMistTextDark,
    outline = SoftBorderOutlineDark,
    outlineVariant = HairlineOutlineDark,
    surfaceContainerLowest = SurfaceLowestDark,
    surfaceContainerLow = SurfaceLowDark,
    surfaceContainer = SurfaceContainerDark,
    surfaceContainerHigh = SurfaceHighDark,
    surfaceContainerHighest = SurfaceHighestDark,
    error = SoftErrorDark,
    onError = OnSoftErrorDark,
    errorContainer = SoftErrorContainerDark,
    onErrorContainer = OnSoftErrorContainerDark,
    scrim = ScrimDark,
    inverseSurface = InverseSurfaceDark,
    inverseOnSurface = InverseOnSurfaceDark
)

val VoxaShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp)
)

@Composable
fun VoxaTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    content: @Composable () -> Unit
) {
    val isDark = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    MaterialTheme(
        colorScheme = if (isDark) VoxaDarkColorScheme else VoxaLightColorScheme,
        typography = VoxaTypography,
        shapes = VoxaShapes,
        content = content
    )
}

