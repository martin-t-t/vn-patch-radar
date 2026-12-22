package io.github.martintt.vnpatchradar.core.vndb

import io.github.martintt.vnpatchradar.core.VisualNovel

/**
 * @property originalTitle in the original script; null when it is the same as the title.
 * @property year of the first release; null when it has no date yet.
 */
data class VisualNovelSearchResult(
    val visualNovel: VisualNovel,
    val originalTitle: String?,
    val year: String?,
)
