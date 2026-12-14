package app.qujing.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** 暗房配色：看照片的工具用深色底，红蜡笔色是唯一的强调色。 */
object QColors {
    val bg = Color(0xFF121315)
    val panel = Color(0xFF1B1C1F)
    val stage = Color(0xFF09090A)
    val ink = Color(0xFFEDEDEA)
    val muted = Color(0xFF9A9CA1)
    val line = Color(0xFF2F3135)
    val accent = Color(0xFFFF6B4A)
    val onAccent = Color(0xFF1B0803)
}

@Composable
fun QujingTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = QColors.accent,
            onPrimary = QColors.onAccent,
            secondary = QColors.accent,
            onSecondary = QColors.onAccent,
            background = QColors.bg,
            onBackground = QColors.ink,
            surface = QColors.panel,
            onSurface = QColors.ink,
            surfaceVariant = QColors.line,
            onSurfaceVariant = QColors.muted,
            outline = QColors.line,
        ),
        content = content,
    )
}
