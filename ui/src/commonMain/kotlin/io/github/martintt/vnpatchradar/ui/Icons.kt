package io.github.martintt.vnpatchradar.ui

import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

internal object Icons {
    val back = icon("back", "M15,5L8,12L15,19")
    val check = icon("check", "M5,12.5L10,17.5L19,7")
    val next = icon("next", "M9,5L16,12L9,19")
    val grid = icon("grid", "M4.5,4.5H10V10H4.5ZM14,4.5H19.5V10H14ZM4.5,14H10V19.5H4.5ZM14,14H19.5V19.5H14Z")
    val row = icon("row", "M8,6H16V18H8ZM3.5,8.5V15.5M20.5,8.5V15.5")
    val scan = icon("scan", "M19.5,12A7.5,7.5 0 1 1 17.3,6.7L19.5,9M19.5,4V9H14.5")
    val search = icon("search", "M10.5,4A6.5,6.5 0 1 1 10.5,17A6.5,6.5 0 1 1 10.5,4ZM15.3,15.3L20,20")

    private fun icon(
        name: String,
        path: String,
    ) = ImageVector
        .Builder(name, defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
        .addPath(
            addPathNodes(path),
            stroke = SolidColor(Palette.text),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ).build()
}
