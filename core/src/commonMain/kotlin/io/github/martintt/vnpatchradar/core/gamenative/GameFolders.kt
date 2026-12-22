package io.github.martintt.vnpatchradar.core.gamenative

import io.github.martintt.vnpatchradar.core.InstalledGame
import io.github.martintt.vnpatchradar.core.Store

/** Finds the folders of games that GameNative keeps where other apps can get to them. */
interface GameFolders {
    /** Empty when there are none, or when this app may not look. */
    suspend fun find(): List<GameFolder>

    /** The Steam IDs that GameNative wrote into the [folder] when the game was started. */
    suspend fun steamIdsIn(folder: GameFolder): Set<String>
}

/** @property name the name of the folder, which is often the title of the game. */
data class GameFolder(
    val store: Store,
    val name: String,
    val path: String,
)

/**
 * Adds the folders to the [games], as far as they are certain.
 *
 * GameNative does not tell where a game is. Steam names the folder, and often uses the title. For
 * other stores, GameNative makes the name from the title.
 */
internal suspend fun GameFolders.addTo(games: List<InstalledGame>): List<InstalledGame> {
    val folders = find()
    val foldersByName = folders.groupBy { it.store to nameKey(it.store, it.name) }
    val gamesByName = games.groupBy { it.store to nameKey(it.store, it.title) }
    val named =
        gamesByName
            .filterKeys { (_, name) -> name.isNotEmpty() }
            .mapNotNull { (key, same) ->
                val game = same.singleOrNull() ?: return@mapNotNull null
                foldersByName[key]?.singleOrNull()?.let { game to it }
            }.toMap()

    val left = games.filter { it.store == Store.STEAM && it !in named }.mapNotNull { it.storeId }.toSet()
    val byId =
        if (left.isEmpty()) {
            emptyMap()
        } else {
            (folders - named.values.toSet())
                .filter { it.store == Store.STEAM }
                .flatMap { folder -> steamIdsIn(folder).filter { it in left }.map { it to folder } }
                .groupBy({ it.first }, { it.second })
        }
    return games.map { game ->
        val folder = named[game] ?: byId[game.storeId]?.singleOrNull()?.takeIf { game.store == Store.STEAM }
        if (folder == null) game else game.copy(folder = folder.path)
    }
}

/** Exports and folders leave out different characters, so only what both keep is compared. */
private fun nameKey(
    store: Store,
    name: String,
) = name
    .lowercase()
    .filter { if (store == Store.STEAM) it.isLetterOrDigit() else it in 'a'..'z' || it in '0'..'9' }
