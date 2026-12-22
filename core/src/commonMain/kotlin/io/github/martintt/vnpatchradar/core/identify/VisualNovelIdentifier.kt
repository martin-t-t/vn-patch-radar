package io.github.martintt.vnpatchradar.core.identify

import io.github.martintt.vnpatchradar.core.InstalledGame
import io.github.martintt.vnpatchradar.core.Store
import io.github.martintt.vnpatchradar.core.db.PatchRadarDatabase
import io.github.martintt.vnpatchradar.core.isFresh
import io.github.martintt.vnpatchradar.core.match.DatabaseMatchStore
import io.github.martintt.vnpatchradar.core.match.ManualMatch
import io.github.martintt.vnpatchradar.core.match.MatchStore
import io.github.martintt.vnpatchradar.core.vndb.VndbClient
import io.github.martintt.vnpatchradar.core.vndb.VndbException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days

/**
 * Finds out which installed games are visual novels. Only Steam games can be looked up so far.
 * What the user said in [matches] always counts more.
 */
class VisualNovelIdentifier(
    private val vndb: VndbClient,
    database: PatchRadarDatabase,
    private val matches: MatchStore = DatabaseMatchStore(database),
    private val clock: Clock = Clock.System,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    private val cache = ReleaseCache(database)

    suspend fun identify(games: List<InstalledGame>): IdentificationResult =
        withContext(dispatcher) {
            val known = cache.load(Store.STEAM).toMutableMap()
            val now = clock.now()
            val due =
                games
                    .mapNotNull { it.steamId }
                    .distinct()
                    .filterNot { id -> known[id]?.fetchedAt?.isFresh(now, MAX_AGE) ?: false }

            var problem: VndbException? = null
            try {
                due.chunked(VndbClient.MAX_IDS_PER_REQUEST).forEach { ids ->
                    val found = vndb.findReleasesBySteamId(ids)
                    cache.save(Store.STEAM, found, now)
                    found.forEach { (id, releases) -> known[id] = CachedReleases(releases, now) }
                }
            } catch (e: VndbException) {
                problem = e
            }

            val manual = matches.load()
            IdentificationResult(games.map { it.identifyFrom(known).correctedBy(manual[it.key]) }, problem)
        }

    private fun InstalledGame.identifyFrom(known: Map<String, CachedReleases>): Identification {
        val id = steamId ?: return Identification.Unidentified(this)
        val releases = known[id]?.releases ?: return Identification.NotChecked(this)
        return if (releases.isEmpty()) {
            Identification.Unidentified(this)
        } else {
            Identification.Identified(this, releases)
        }
    }

    private fun Identification.correctedBy(match: ManualMatch?): Identification =
        when (match) {
            null -> {
                this
            }

            is ManualMatch.Linked -> {
                val id = match.visualNovel.vndbId
                val releases = (this as? Identification.Identified)?.releases.orEmpty()
                Identification.Matched(
                    game,
                    match.visualNovel,
                    releases.filter { release -> release.visualNovels.any { it.vndbId == id } },
                )
            }

            ManualMatch.NotVisualNovel -> {
                Identification.Hidden(game)
            }
        }

    private val InstalledGame.steamId: String?
        get() = storeId?.takeIf { store == Store.STEAM && STEAM_ID.matches(it) }

    private companion object {
        val MAX_AGE = 7.days
        val STEAM_ID = Regex("[1-9][0-9]{0,9}")
    }
}
