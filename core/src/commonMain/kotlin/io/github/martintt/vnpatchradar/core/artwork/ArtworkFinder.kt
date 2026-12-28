package io.github.martintt.vnpatchradar.core.artwork

import io.github.martintt.vnpatchradar.core.vndb.VndbClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A game to find a picture for. The [steamId] is null when it is not from Steam. */
data class ArtworkTarget(
    val steamId: String?,
    val vndbId: String,
)

/** Finds a wide picture for games, to fill the screen with. */
fun interface ArtworkSource {
    /** Returns the addresses of the pictures. Games without one are left out. Never throws because of the network. */
    suspend fun find(targets: List<ArtworkTarget>): Map<ArtworkTarget, String>
}

/** Prefers the artwork of the Steam library, which is made for this, over a screenshot from VNDB. */
class ArtworkFinder(
    private val steam: SteamArtwork,
    private val vndb: VndbClient,
) : ArtworkSource {
    /** Reading the answers takes long enough to freeze the screen, so it happens elsewhere. */
    override suspend fun find(targets: List<ArtworkTarget>): Map<ArtworkTarget, String> =
        withContext(Dispatchers.Default) {
            val heroes = lookUp(targets.mapNotNull { it.steamId }, SteamArtwork.MAX_IDS_PER_REQUEST, steam::findHeroes)
            val without = targets.filter { it.steamId !in heroes }.map { it.vndbId }
            val screenshots = lookUp(without, VndbClient.MAX_IDS_PER_REQUEST, vndb::findScreenshots)
            targets
                .mapNotNull { target ->
                    (target.steamId?.let(heroes::get) ?: screenshots[target.vndbId])?.let { target to it }
                }.toMap()
        }

    private suspend fun lookUp(
        ids: List<String>,
        atOnce: Int,
        find: suspend (List<String>) -> Map<String, String>,
    ): Map<String, String> {
        val found = mutableMapOf<String, String>()
        for (some in ids.distinct().chunked(atOnce)) {
            try {
                found += find(some)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // The app works without pictures, so there is nothing to tell the user.
                break
            }
        }
        return found
    }
}
