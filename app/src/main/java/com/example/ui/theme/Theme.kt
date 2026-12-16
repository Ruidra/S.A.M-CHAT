package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val SamDarkColorScheme = darkColorScheme(
    primary = SamElectricCyan,
    onPrimary = SamDeepOnCyan,
    primaryContainer = SamPrimaryContainerDark,
    onPrimaryContainer = SamOnPrimaryContainerDark,
    secondary = SamCobaltBlue,
    onSecondary = Color.White,
    secondaryContainer = SamSecondaryContainerDark,
    onSecondaryContainer = SamOnSecondaryContainerDark,
    tertiary = SamEncryptedTeal,
    onTertiary = SamDeepOnTeal,
    tertiaryContainer = SamTertiaryContainerDark,
    onTertiaryContainer = SamOnTertiaryContainerDark,
    background = SamObsidianBg,
    onBackground = SamTextPrimaryDark,
    surface = SamMidnightSurface,
    onSurface = SamTextPrimaryDark,
    surfaceVariant = SamNavyContainer,
    onSurfaceVariant = SamTextSecondaryDark,
    surfaceContainerLowest = SamObsidianBg,
    surfaceContainerLow = SamNavyContainerLow,
    surfaceContainer = SamNavyContainer,
    surfaceContainerHigh = SamNavyContainerHigh,
    surfaceContainerHighest = SamNavyContainerHighest,
    outline = SamOutlineDark,
    outlineVariant = SamOutlineVariantDark,
    error = SamErrorDark,
    onError = SamDeepOnCyan,
    errorContainer = SamErrorContainerDark,
    onErrorContainer = SamOnErrorContainerDark
)

private val SamLightColorScheme = lightColorScheme(
    primary = SamRoyalBlue,
    onPrimary = Color.White,
    primaryContainer = SamPrimaryContainerLight,
    onPrimaryContainer = SamOnPrimaryContainerLight,
    secondary = SamAzure,
    onSecondary = Color.White,
    secondaryContainer = SamSecondaryContainerLight,
    onSecondaryContainer = SamOnSecondaryContainerLight,
    tertiary = SamTealLight,
    onTertiary = Color.White,
    tertiaryContainer = SamTertiaryContainerLight,
    onTertiaryContainer = SamOnTertiaryContainerLight,
    background = SamArcticBg,
    onBackground = SamTextPrimaryLight,
    surface = SamPureSurface,
    onSurface = SamTextPrimaryLight,
    surfaceVariant = SamLightContainer,
    onSurfaceVariant = SamTextSecondaryLight,
    surfaceContainerLowest = SamPureSurface,
    surfaceContainerLow = SamLightContainerLow,
    surfaceContainer = SamLightContainer,
    surfaceContainerHigh = SamLightContainerHigh,
    surfaceContainerHighest = SamLightContainerHighest,
    outline = SamOutlineLight,
    outlineVariant = SamOutlineVariantLight,
    error = SamErrorLight,
    onError = Color.White
)

val SamShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(30.dp)
)

@Composable
fun SamChatTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) SamDarkColorScheme else SamLightColorScheme
    MaterialTheme(
        colorScheme = colorScheme,
        typography = SamTypography,
        shapes = SamShapes,
        content = content
    )
}
