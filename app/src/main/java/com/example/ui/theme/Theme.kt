package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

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

val VoxaShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp)
)

@Composable
fun VoxaTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = VoxaLightColorScheme,
        typography = VoxaTypography,
        shapes = VoxaShapes,
        content = content
    )
}
