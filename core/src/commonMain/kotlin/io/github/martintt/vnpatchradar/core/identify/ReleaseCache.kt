package io.github.martintt.vnpatchradar.core.identify

import io.github.martintt.vnpatchradar.core.Cover
import io.github.martintt.vnpatchradar.core.Store
import io.github.martintt.vnpatchradar.core.VisualNovel
import io.github.martintt.vnpatchradar.core.db.PatchRadarDatabase
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlin.time.Instant

internal data class CachedReleases(
    val releases: List<StoreRelease>,
    val fetchedAt: Instant,
)

/** Remembers what VNDB answered for each store ID, including that it has no match. */
internal class ReleaseCache(
    database: PatchRadarDatabase,
) {
    private val queries = database.storeLookupQueries

    fun load(store: Store): Map<String, CachedReleases> =
        queries
            .selectByStore(store.name)
            .executeAsList()
            .mapNotNull { row ->
                decode(row.releases)?.let {
                    row.storeId to CachedReleases(it, Instant.fromEpochMilliseconds(row.fetchedAt))
                }
            }.toMap()

    fun save(
        store: Store,
        releases: Map<String, List<StoreRelease>>,
        fetchedAt: Instant,
    ) = queries.transaction {
        releases.forEach { (storeId, found) ->
            queries.upsert(
                store = store.name,
                storeId = storeId,
                releases = Json.encodeToString(found.map(::ReleaseRow)),
                fetchedAt = fetchedAt.toEpochMilliseconds(),
            )
        }
    }

    /** Null for a row this version cannot read, which is then fetched again. */
    private fun decode(json: String): List<StoreRelease>? =
        try {
            Json.decodeFromString<List<ReleaseRow>>(json).map { it.toRelease() }
        } catch (_: SerializationException) {
            null
        }
}

@Serializable
private data class ReleaseRow(
    val id: String,
    val title: String,
    val languages: Set<String>,
    val adult: Boolean,
    val visualNovels: List<VisualNovelRow>,
) {
    constructor(release: StoreRelease) : this(
        id = release.vndbId,
        title = release.title,
        languages = release.languages,
        adult = release.adult,
        visualNovels =
            release.visualNovels.map(::VisualNovelRow),
    )

    fun toRelease() = StoreRelease(id, title, languages, adult, visualNovels.map { it.toVisualNovel() })
}

/** How a visual novel is stored. */
@Serializable
internal data class VisualNovelRow(
    val id: String,
    val title: String,
    val coverUrl: String?,
    val coverSafe: Boolean,
) {
    constructor(visualNovel: VisualNovel) : this(
        visualNovel.vndbId,
        visualNovel.title,
        visualNovel.cover?.url,
        visualNovel.cover?.safe ?: false,
    )

    fun toVisualNovel() = VisualNovel(id, title, coverUrl?.let { Cover(it, coverSafe) })
}
