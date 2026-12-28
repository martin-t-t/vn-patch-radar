package io.github.martintt.vnpatchradar.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import kotlinx.coroutines.delay

/** How much of the artwork is covered, so that what is over it can be read. */
internal enum class Shade {
    /** Text is at the bottom left. */
    BOTTOM,

    /** Text fills the left side. */
    LEFT,

    /** Text is everywhere. */
    ALL,
}

/** @property isCover whether it is a small cover, as there is no wide picture. */
private data class Picture(
    val url: String,
    val isCover: Boolean,
)

private fun pictureOf(
    game: LibraryGame,
    state: AppState,
): Picture? =
    state.artwork[game.id]?.let { Picture(it, isCover = false) }
        ?: game.visualNovel.cover
            ?.takeIf { it.safe || state.settings.showAdult }
            ?.let { Picture(it.url, isCover = true) }

/**
 * Fills the screen with the artwork of the [game].
 *
 * @param progress from 0 to 1 while something is being done to the game. The artwork gets its colours back with it.
 */
@Composable
internal fun Backdrop(
    game: LibraryGame?,
    state: AppState,
    shade: Shade,
    progress: Float? = null,
) = Box(Modifier.fillMaxSize().background(Palette.background)) {
    Crossfade(settled(game?.let { pictureOf(it, state) }), animationSpec = tween(FADE_MS)) { picture ->
        when {
            picture == null -> Unit
            progress == null -> Artwork(picture)
            else -> UnveiledArtwork(picture, progress)
        }
    }
    Box(
        Modifier.fillMaxSize().drawWithCache {
            val shades = shadesOf(shade)
            onDrawBehind { shades.forEach { drawRect(it) } }
        },
    )
}

/** Waits until the user stops at a game, as reading the large pictures of all games in between would be slow. */
@Composable
private fun settled(picture: Picture?): Picture? {
    var settled by remember { mutableStateOf(picture) }
    LaunchedEffect(picture) {
        if (settled != null) delay(SETTLE_MS)
        settled = picture
    }
    return settled
}

@Composable
private fun UnveiledArtwork(
    picture: Picture,
    progress: Float,
) = Box(Modifier.fillMaxSize()) {
    Artwork(picture, colorFilter = GREY)
    Artwork(
        picture,
        Modifier.drawWithContent {
            val edge = size.width * progress.coerceIn(0f, 1f)
            clipRect(right = edge) { this@drawWithContent.drawContent() }
            drawLine(Color.White, Offset(edge, 0f), Offset(edge, size.height), strokeWidth = 2.dp.toPx())
        },
    )
}

@Composable
private fun Artwork(
    picture: Picture,
    modifier: Modifier = Modifier,
    colorFilter: ColorFilter? = null,
) = AsyncImage(
    model = picture.url,
    contentDescription = null,
    contentScale = ContentScale.Crop,
    // The text is on the left, so what is in the middle of the picture moves a little to the right.
    alignment = BiasAlignment(horizontalBias = -0.3f, verticalBias = -0.4f),
    colorFilter = colorFilter,
    filterQuality = FilterQuality.High,
    modifier = modifier.fillMaxSize().then(if (picture.isCover) Modifier.blur(28.dp) else Modifier),
)

/** Leaves the right side to the artwork where there is room for that. */
@Composable
internal fun BesideArtwork(content: @Composable () -> Unit) =
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val width = if (maxWidth < 800.dp) maxWidth else (maxWidth * 0.56f).coerceIn(520.dp, 780.dp)
        Box(Modifier.width(width).fillMaxHeight()) { content() }
    }

private const val FADE_MS = 350
private const val SETTLE_MS = 150L

private val GREY =
    ColorFilter.colorMatrix(
        ColorMatrix().apply {
            setToSaturation(0f)
            timesAssign(ColorMatrix().apply { setToScale(0.55f, 0.55f, 0.55f, 1f) })
        },
    )

private fun dark(alpha: Float) = Palette.background.copy(alpha = alpha)

private fun shadesOf(shade: Shade) =
    when (shade) {
        Shade.BOTTOM -> {
            listOf(
                Brush.verticalGradient(0f to dark(0.6f), 0.16f to dark(0f)),
                Brush.verticalGradient(0.2f to dark(0f), 0.4f to dark(0.25f), 0.7f to dark(0.84f), 1f to dark(0.96f)),
                Brush.horizontalGradient(0f to dark(0.62f), 0.56f to dark(0f)),
            )
        }

        Shade.LEFT -> {
            listOf(Brush.horizontalGradient(0f to dark(0.96f), 0.44f to dark(0.92f), 0.76f to dark(0.08f)))
        }

        Shade.ALL -> {
            listOf(Brush.verticalGradient(0f to dark(0.84f), 1f to dark(0.9f)))
        }
    }
