package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val WiShareDarkColorScheme = darkColorScheme(
    primary = WiSharePurple,
    onPrimary = Color.White,
    primaryContainer = WiSharePurpleContainer,
    onPrimaryContainer = WiSharePurpleBright,
    secondary = WiShareBlue,
    onSecondary = Color(0xFF041D2E),
    secondaryContainer = WiShareBlueContainer,
    onSecondaryContainer = WiShareBlue,
    tertiary = WiShareBlueDeep,
    onTertiary = Color.White,
    background = DarkCharcoalBg,
    onBackground = DarkTextPrimary,
    surface = DarkCharcoalSurface,
    onSurface = DarkTextPrimary,
    surfaceVariant = DarkCharcoalSurfaceVariant,
    onSurfaceVariant = DarkTextSecondary,
    surfaceContainerHigh = DarkCharcoalSurfaceHigh,
    outline = DarkOutline,
    outlineVariant = Color(0xFF232638),
    error = StatusError,
    onError = Color.White
)

private val WiShareLightColorScheme = lightColorScheme(
    primary = LightPurplePrimary,
    onPrimary = Color.White,
    primaryContainer = LightPurpleContainer,
    onPrimaryContainer = Color(0xFF24147A),
    secondary = LightBlueSecondary,
    onSecondary = Color.White,
    secondaryContainer = LightBlueContainer,
    onSecondaryContainer = Color(0xFF073654),
    tertiary = WiShareBlueDeep,
    onTertiary = Color.White,
    background = LightBg,
    onBackground = LightTextPrimary,
    surface = LightSurface,
    onSurface = LightTextPrimary,
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = LightTextSecondary,
    surfaceContainerHigh = Color(0xFFE5E8F2),
    outline = LightOutline,
    outlineVariant = Color(0xFFE3E6F0),
    error = StatusError,
    onError = Color.White
)

val WiShareShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun WiShareTheme(
    darkTheme: Boolean = true,
    isUrdu: Boolean = false,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) WiShareDarkColorScheme else WiShareLightColorScheme
    val typography = buildWiShareTypography(isUrdu = isUrdu)

    MaterialTheme(
        colorScheme = colorScheme,
        typography = typography,
        shapes = WiShareShapes,
        content = content
    )
}
