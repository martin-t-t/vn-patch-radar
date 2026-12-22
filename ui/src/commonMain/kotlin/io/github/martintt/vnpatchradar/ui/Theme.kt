package io.github.martintt.vnpatchradar.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal object Palette {
    val background = Color(0xFF13171A)
    val surface = Color(0xFF1C2226)
    val raised = Color(0xFF2A343A)
    val line = Color(0xFF3B484F)
    val text = Color(0xFFF1F4F2)
    val muted = Color(0xFFAEBBC0)
    val accent = Color(0xFFFF8F5E)
    val language = Color(0xFF93D2F2)
    val restoration = Color(0xFFF5AFC8)
    val other = Color(0xFFCDD884)
}

internal object Type {
    val title = TextStyle(fontSize = 26.sp, lineHeight = 32.sp, fontWeight = FontWeight.ExtraBold)
    val heading = TextStyle(fontSize = 19.sp, lineHeight = 25.sp, fontWeight = FontWeight.Bold)
    val strong = TextStyle(fontSize = 17.sp, lineHeight = 23.sp, fontWeight = FontWeight.SemiBold)
    val body = TextStyle(fontSize = 16.sp, lineHeight = 22.sp)
    val label = TextStyle(fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium)
}

internal val CornerShape = RoundedCornerShape(8.dp)

@Composable
internal fun AppTheme(content: @Composable () -> Unit) =
    MaterialTheme(
        colorScheme =
            darkColorScheme(
                primary = Palette.accent,
                onPrimary = Palette.background,
                background = Palette.background,
                onBackground = Palette.text,
                surface = Palette.surface,
                onSurface = Palette.text,
                onSurfaceVariant = Palette.muted,
                outline = Palette.line,
            ),
        content = content,
    )
