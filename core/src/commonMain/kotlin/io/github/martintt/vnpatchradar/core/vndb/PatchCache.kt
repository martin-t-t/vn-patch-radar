package io.github.martintt.vnpatchradar.core.vndb

import io.github.martintt.vnpatchradar.core.db.PatchRadarDatabase
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlin.time.Instant

internal data class CachedPatches(
    val patches: List<PatchDto>,
    val fetchedAt: Instant,
)

/**
 * Remembers the patches VNDB listed for each visual novel, including that there are none.
 * They are kept as VNDB sent them, since their type depends on the installed release.
 */
internal class PatchCache(
    database: PatchRadarDatabase,
) {
    private val queries = database.patchLookupQueries

    /** Null when there is no entry, or one this version cannot read, which is then fetched again. */
    fun load(visualNovelId: String): CachedPatches? {
        val row = queries.selectByVisualNovel(visualNovelId).executeAsOneOrNull() ?: return null
        return try {
            CachedPatches(Json.decodeFromString(row.patches), Instant.fromEpochMilliseconds(row.fetchedAt))
        } catch (_: SerializationException) {
            null
        }
    }

    fun save(
        patches: Map<String, List<PatchDto>>,
        fetchedAt: Instant,
    ) = queries.transaction {
        patches.forEach { (visualNovelId, found) ->
            queries.upsert(visualNovelId, Json.encodeToString(found), fetchedAt.toEpochMilliseconds())
        }
    }
}
