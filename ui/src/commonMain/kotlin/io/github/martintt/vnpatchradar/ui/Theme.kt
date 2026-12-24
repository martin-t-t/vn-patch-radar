package io.github.martintt.vnpatchradar.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/** Most of these are seen over the artwork of a game, so they let it through. */
internal object Palette {
    val background = Color(0xFF080B12)

    /** For what has to hide everything behind it. */
    val panel = Color(0xFF141A26)

    /** For what is read over bright artwork. */
    val shade = Color(0xD90C111C)
    val surface = Color(0x17FFFFFF)
    val raised = Color(0x29FFFFFF)
    val line = Color(0x33FFFFFF)
    val text = Color(0xFFFFFFFF)
    val muted = Color(0xFFC3CAD8)

    /** For the focus of the controller, and for problems. */
    val accent = Color(0xFFFF7A6B)
}

/** The font of the app. Set it before anything is shown. */
object AppFont {
    var family: FontFamily = FontFamily.Default
}

internal object Type {
    val hero = style(68, 70, FontWeight.ExtraBold).copy(letterSpacing = (-0.02).em)
    val smallHero = style(46, 48, FontWeight.ExtraBold).copy(letterSpacing = (-0.02).em)
    val title = style(34, 38, FontWeight.ExtraBold).copy(letterSpacing = (-0.01).em)
    val heading = style(19, 25, FontWeight.Bold)
    val strong = style(17, 23, FontWeight.SemiBold)
    val body = style(16, 22, FontWeight.Normal)
    val label = style(15, 19, FontWeight.SemiBold)

    private fun style(
        size: Int,
        line: Int,
        weight: FontWeight,
    ) = TextStyle(fontSize = size.sp, lineHeight = line.sp, fontWeight = weight, fontFamily = AppFont.family)
}

internal val CornerShape = RoundedCornerShape(12.dp)
internal val CoverShape = RoundedCornerShape(10.dp)
internal val PillShape = RoundedCornerShape(percent = 50)

/** Whether the window is large, as on the Steam Deck, or small, as on the Ayn Thor. */
internal val LocalRoomy = compositionLocalOf { false }

/** The space between the content and the edge of the screen. */
internal val margin @Composable get() = if (LocalRoomy.current) 48.dp else 28.dp

@Composable
internal fun AppTheme(content: @Composable () -> Unit) =
    MaterialTheme(
        colorScheme =
            darkColorScheme(
                primary = Palette.text,
                onPrimary = Palette.background,
                background = Palette.background,
                onBackground = Palette.text,
                surface = Palette.panel,
                onSurface = Palette.text,
                onSurfaceVariant = Palette.muted,
                outline = Palette.line,
            ),
        content = content,
    )
