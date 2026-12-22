package io.github.martintt.vnpatchradar.patching

import io.github.martintt.vnpatchradar.core.Store
import io.github.martintt.vnpatchradar.core.gamenative.GameFolder
import io.github.martintt.vnpatchradar.core.gamenative.GameFolders
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/**
 * Looks into the public folders of GameNative. Their layout is not documented: it was read from the
 * source of GameNative 1.4.2.
 *
 * @param roots the folder `GameNative` of each drive. They do not need to exist.
 */
class GameNativeFolders(
    private val roots: () -> List<File>,
) : GameFolders {
    override suspend fun find(): List<GameFolder> =
        withContext(Dispatchers.IO) {
            roots().flatMap { root ->
                STORES.flatMap { (store, path) ->
                    root
                        .resolve(path)
                        .listFiles()
                        .orEmpty()
                        // Missing while GameNative downloads, updates or repairs the game.
                        .filter { it.resolve(".download_complete").isFile }
                        .map { GameFolder(store, it.name, it.path) }
                }
            }
        }

    override suspend fun steamIdsIn(folder: GameFolder): Set<String> =
        withContext(Dispatchers.IO) {
            File(folder.path)
                .walkTopDown()
                .maxDepth(MAX_DEPTH)
                .filter { it.name == "steam_appid.txt" && it.length() < MAX_BYTES }
                .mapNotNull {
                    try {
                        it.readText().trim()
                    } catch (_: IOException) {
                        null
                    }
                }.toSet()
        }

    private companion object {
        val STORES =
            listOf(
                Store.STEAM to "Steam/steamapps/common",
                Store.GOG to "GOG/games/common",
                Store.EPIC to "Epic/games",
                Store.AMAZON to "Amazon/games",
            )

        /** The file is next to Steam's library, which Unity games keep four folders down. */
        const val MAX_DEPTH = 6
        const val MAX_BYTES = 64
    }
}
