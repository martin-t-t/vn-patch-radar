package io.github.martintt.vnpatchradar.core.match

import io.github.martintt.vnpatchradar.core.InstalledGame
import io.github.martintt.vnpatchradar.core.VisualNovel

/** What the user said about a game. It counts more than what VNDB says. */
sealed interface ManualMatch {
    data class Linked(
        val visualNovel: VisualNovel,
    ) : ManualMatch

    data object NotVisualNovel : ManualMatch
}

interface MatchStore {
    /** All matches, by [InstalledGame.key]. */
    fun load(): Map<String, ManualMatch>

    fun save(
        game: InstalledGame,
        match: ManualMatch,
    )

    fun remove(game: InstalledGame)
}
