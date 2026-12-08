package app.sparecam.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** Colours taken from the homepage mockup: white screens, a blue header. */
object SpareColors {
    val Blue = Color(0xFF0A7CC6)
    val BlueDark = Color(0xFF08609A)
    val PillBlue = Color(0xFF9ACBEE)
    val PillGrey = Color(0xFFE3EEF6)
    val Green = Color(0xFF2E9E4F)
    val GreenText = Color(0xFF1E7B3E)
    val StandbyText = Color(0xFF1F6FB2)
    val Red = Color(0xFFD93A3A)
    val Amber = Color(0xFFB26B00)
    val Text = Color(0xFF1F2328)
    val TextMuted = Color(0xFF6B7280)
    val Line = Color(0xFFE5E7EB)
    val Surface = Color(0xFFF5F7FA)
}

private val scheme = lightColorScheme(
    primary = SpareColors.Blue,
    onPrimary = Color.White,
    secondary = SpareColors.Green,
    onSecondary = Color.White,
    background = Color.White,
    onBackground = SpareColors.Text,
    surface = Color.White,
    onSurface = SpareColors.Text,
    surfaceVariant = SpareColors.Surface,
    onSurfaceVariant = SpareColors.TextMuted,
    outline = SpareColors.Line,
    error = SpareColors.Red,
)

@Composable
fun SpareCamTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = scheme, content = content)
}
