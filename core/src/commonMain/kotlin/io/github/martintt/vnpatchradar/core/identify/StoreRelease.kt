package io.github.martintt.vnpatchradar.core.identify

import io.github.martintt.vnpatchradar.core.VisualNovel

/**
 * The VNDB release that a store sells, as opposed to a patch for it.
 *
 * @property vndbId VNDB release ID, such as `r64727`.
 * @property languages VNDB codes of the languages the release ships with.
 * @property adult true when the release itself has adult content.
 * @property visualNovels more than one for bundles.
 */
data class StoreRelease(
    val vndbId: String,
    val title: String,
    val languages: Set<String>,
    val adult: Boolean,
    val visualNovels: List<VisualNovel>,
)
