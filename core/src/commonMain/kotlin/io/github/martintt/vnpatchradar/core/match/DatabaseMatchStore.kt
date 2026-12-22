package io.github.martintt.vnpatchradar.core.match

import io.github.martintt.vnpatchradar.core.InstalledGame
import io.github.martintt.vnpatchradar.core.db.PatchRadarDatabase
import io.github.martintt.vnpatchradar.core.identify.VisualNovelRow
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

class DatabaseMatchStore(
    database: PatchRadarDatabase,
) : MatchStore {
    private val queries = database.gameMatchQueries

    override fun load(): Map<String, ManualMatch> =
        queries
            .selectAll()
            .executeAsList()
            .mapNotNull { row -> decode(row.visualNovel)?.let { row.gameKey to it } }
            .toMap()

    override fun save(
        game: InstalledGame,
        match: ManualMatch,
    ) {
        val visualNovel =
            when (match) {
                is ManualMatch.Linked -> Json.encodeToString(VisualNovelRow(match.visualNovel))
                ManualMatch.NotVisualNovel -> null
            }
        queries.upsert(game.key, visualNovel)
    }

    override fun remove(game: InstalledGame) {
        queries.delete(game.key)
    }

    /** Null for a row this version cannot read. */
    private fun decode(json: String?): ManualMatch? =
        try {
            if (json == null) {
                ManualMatch.NotVisualNovel
            } else {
                ManualMatch.Linked(Json.decodeFromString<VisualNovelRow>(json).toVisualNovel())
            }
        } catch (_: SerializationException) {
            null
        }
}
