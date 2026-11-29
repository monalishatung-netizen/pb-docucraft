package com.universalconverter.app.core.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Teal = Color(0xFF13E4CE)
private val TealDark = Color(0xFF008F82)
private val Navy = Color(0xFF0C101C)

private val DarkScheme = darkColorScheme(
    primary = Teal,
    onPrimary = Navy,
    primaryContainer = Color(0xFF0B4A45),
    onPrimaryContainer = Color(0xFFB8FFF6),
    secondary = Color(0xFF4FC3F7),
    tertiaryContainer = Color(0xFF1E3A5F),
    onTertiaryContainer = Color(0xFFD6E8FF),
    background = Navy,
    onBackground = Color(0xFFE8F1F2),
    surface = Color(0xFF121826),
    onSurface = Color(0xFFE8F1F2),
    surfaceVariant = Color(0xFF1C2433),
    onSurfaceVariant = Color(0xFFB4C2C8)
)

private val LightScheme = lightColorScheme(
    primary = TealDark,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFB8FFF6),
    onPrimaryContainer = Color(0xFF00201D),
    secondary = Color(0xFF0277BD),
    tertiaryContainer = Color(0xFFD6E8FF),
    onTertiaryContainer = Color(0xFF0B2A4A),
    background = Color(0xFFF5FBFB),
    surface = Color(0xFFFFFFFF),
    surfaceVariant = Color(0xFFE3EEEE)
)

/** PB Docucraft brand theme. When embedded, the host app's MaterialTheme is used instead. */
@Composable
fun ConverterTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) DarkScheme else LightScheme,
        content = content
    )
}
