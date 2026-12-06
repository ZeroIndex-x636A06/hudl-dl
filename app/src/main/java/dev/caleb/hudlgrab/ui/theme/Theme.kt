package dev.caleb.hudlgrab.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object Brand {
    val ink = Color(0xFF0B0D10)
    val surface = Color(0xFF14171C)
    val surfaceHi = Color(0xFF1D222A)
    val stroke = Color(0xFF2A313B)
    val accent = Color(0xFFFFC53D)
    val text = Color(0xFFECEFF3)
    val muted = Color(0xFF98A2B3)
    val ok = Color(0xFF3DDC84)
}

private val Scheme = darkColorScheme(
    primary = Brand.accent,
    onPrimary = Color(0xFF131313),
    secondary = Brand.accent,
    onSecondary = Color(0xFF131313),
    background = Brand.ink,
    onBackground = Brand.text,
    surface = Brand.surface,
    onSurface = Brand.text,
    surfaceVariant = Brand.surfaceHi,
    onSurfaceVariant = Brand.muted,
    outline = Brand.stroke,
    outlineVariant = Brand.stroke,
    surfaceContainer = Brand.surface,
    surfaceContainerHigh = Brand.surfaceHi,
    surfaceContainerHighest = Brand.surfaceHi,
)

@Composable
fun HudlDlTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Scheme, content = content)
}
