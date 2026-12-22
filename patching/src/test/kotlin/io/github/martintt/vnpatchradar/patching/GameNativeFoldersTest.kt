package io.github.martintt.vnpatchradar.patching

import io.github.martintt.vnpatchradar.core.Store
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import kotlin.test.Test
import kotlin.test.assertEquals

class GameNativeFoldersTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val folders by lazy {
        GameNativeFolders { listOf("card/GameNative", "usb/GameNative", "gone").map { temporary.root.resolve(it) } }
    }

    @Test
    fun findsCompleteGamesOfAllStores() =
        runBlocking {
            game("card/GameNative/Steam/steamapps/common/Alpha")
            game("card/GameNative/GOG/games/common/Beta")
            game("card/GameNative/Epic/games/Gamma")
            game("usb/GameNative/Amazon/games/Delta")
            file("card/GameNative/Steam/steamapps/common/Unfinished/game.exe", "")
            file("card/GameNative/Steam/steamapps/common/file.txt", "")

            assertEquals(
                setOf(Store.STEAM to "Alpha", Store.GOG to "Beta", Store.EPIC to "Gamma", Store.AMAZON to "Delta"),
                folders.find().map { it.store to it.name }.toSet(),
            )
        }

    @Test
    fun readsTheSteamIds() =
        runBlocking {
            game("card/GameNative/Steam/steamapps/common/Alpha")
            file("card/GameNative/Steam/steamapps/common/Alpha/A_Data/Plugins/x86_64/steam_appid.txt", "480\n")
            file(
                "card/GameNative/Steam/steamapps/common/Alpha/A_Data/Plugins/x86_64/steam_settings/steam_appid.txt",
                "702050",
            )
            file("card/GameNative/Steam/steamapps/common/Alpha/other.txt", "1")
            assertEquals(setOf("480", "702050"), folders.steamIdsIn(folders.find().single()))
        }

    private fun game(path: String) = file("$path/.download_complete", "")

    private fun file(
        path: String,
        text: String,
    ) = temporary.root
        .resolve(path)
        .apply { parentFile.mkdirs() }
        .writeText(text)
}
