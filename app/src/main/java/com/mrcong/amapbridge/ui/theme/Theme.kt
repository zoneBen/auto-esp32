package com.mrcong.amapbridge.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val LightColors = lightColorScheme(
    primary = Color(0xFF0B5FA5),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD3E4FF),
    onPrimaryContainer = Color(0xFF001C38),
    secondary = Color(0xFF2F6B3A),
    onSecondary = Color.White,
    tertiary = Color(0xFF9A4A00),
    background = Color(0xFFF6F8FB),
    onBackground = Color(0xFF171C22),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF171C22),
    surfaceVariant = Color(0xFFE3E8F0),
    onSurfaceVariant = Color(0xFF44506A),
    error = Color(0xFFB3261E),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF9CCBFF),
    onPrimary = Color(0xFF00315A),
    primaryContainer = Color(0xFF17497A),
    onPrimaryContainer = Color(0xFFD3E4FF),
    secondary = Color(0xFF9BD6A5),
    onSecondary = Color(0xFF00391A),
    tertiary = Color(0xFFFFB77A),
    background = Color(0xFF0E1116),
    onBackground = Color(0xFFE2E6EE),
    surface = Color(0xFF151A21),
    onSurface = Color(0xFFE2E6EE),
    surfaceVariant = Color(0xFF263040),
    onSurfaceVariant = Color(0xFFB9C4D6),
    error = Color(0xFFFFB4AB),
)

@Composable
fun AmapBridgeTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        content = content,
    )
}
