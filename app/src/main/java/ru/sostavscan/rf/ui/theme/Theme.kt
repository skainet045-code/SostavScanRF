package ru.sostavscan.rf.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val DarkColors = darkColorScheme(
    primary = Color(0xFF00E676),
    onPrimary = Color(0xFF00210F),
    secondary = Color(0xFFFFB300),
    error = Color(0xFFFF5252),
    background = Color(0xFF090B0E),
    surface = Color(0xFF11161B),
    surfaceVariant = Color(0xFF1B2229),
    onSurface = Color(0xFFE8EEF2),
    onSurfaceVariant = Color(0xFFA8B2BC)
)

@Composable
fun SostavScanTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = DarkColors, content = content)
}
