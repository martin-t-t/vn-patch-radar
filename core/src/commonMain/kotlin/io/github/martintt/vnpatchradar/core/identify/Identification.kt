package io.github.martintt.vnpatchradar.core.identify

import io.github.martintt.vnpatchradar.core.InstalledGame
import io.github.martintt.vnpatchradar.core.VisualNovel
import io.github.martintt.vnpatchradar.core.vndb.VndbException

sealed interface Identification {
    val game: InstalledGame

    /** VNDB knows the game. It can have several [releases], and each can cover several visual novels. */
    data class Identified(
        override val game: InstalledGame,
        val releases: List<StoreRelease>,
    ) : Identification {
        val visualNovels: List<VisualNovel> get() = releases.flatMap { it.visualNovels }.distinctBy { it.vndbId }
    }

    /** VNDB has no such game, or the game has no ID to look up. Usually not a visual novel. */
    data class Unidentified(
        override val game: InstalledGame,
    ) : Identification

    /** VNDB could not be asked and nothing is cached, so nothing is known about the game yet. */
    data class NotChecked(
        override val game: InstalledGame,
    ) : Identification
}

/**
 * @property identifications one entry per game, in the order the games were given.
 * @property problem why VNDB could not be asked for every game that needed it. The
 *   identifications then come from the cache, however old, where there is one.
 */
data class IdentificationResult(
    val identifications: List<Identification>,
    val problem: VndbException?,
)
