package com.mikweb.healthchecksync.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object Brand {
    val Teal = Color(0xFF0F8F7A)
    val TealLight = Color(0xFF5EE0C4)
    val Amber = Color(0xFFE0A100)
    val Red = Color(0xFFD64545)
    val Grey = Color(0xFF8A9A98)
}

private val Light = lightColorScheme(
    primary = Color(0xFF0B6F5E), onPrimary = Color.White,
    primaryContainer = Color(0xFFC9F2E6), onPrimaryContainer = Color(0xFF00382F),
    secondary = Color(0xFF3C5A8A), onSecondary = Color.White,
    secondaryContainer = Color(0xFFD7E3FF), onSecondaryContainer = Color(0xFF0B1E3A),
    background = Color(0xFFF6FAF9), onBackground = Color(0xFF111B19),
    surface = Color(0xFFF6FAF9), onSurface = Color(0xFF111B19),
    surfaceVariant = Color(0xFFDDE8E5), onSurfaceVariant = Color(0xFF3B4947),
    error = Color(0xFFB3261E), outline = Color(0xFF6B7A77),
)

private val Dark = darkColorScheme(
    primary = Brand.TealLight, onPrimary = Color(0xFF00382F),
    primaryContainer = Color(0xFF0B5448), onPrimaryContainer = Color(0xFFC9F2E6),
    secondary = Color(0xFFABC7FF), onSecondary = Color(0xFF0B2A5A),
    secondaryContainer = Color(0xFF254170), onSecondaryContainer = Color(0xFFD7E3FF),
    background = Color(0xFF0C1413), onBackground = Color(0xFFE0ECE9),
    surface = Color(0xFF0C1413), onSurface = Color(0xFFE0ECE9),
    surfaceVariant = Color(0xFF1C2927), onSurfaceVariant = Color(0xFFB4C4C1),
    error = Color(0xFFFFB4AB), outline = Color(0xFF8A9A98),
)

@Composable
fun HcTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (dark) Dark else Light, content = content)
}
