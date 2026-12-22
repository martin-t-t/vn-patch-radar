package io.github.martintt.vnpatchradar.core.gamenative

import io.github.martintt.vnpatchradar.core.InstalledGame
import io.github.martintt.vnpatchradar.core.Store
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class GameFoldersTest {
    @Test
    fun matchesNamesWithoutTheirPunctuation() =
        check(
            games = listOf(steam("1", "STEINS_GATE"), steam("2", "月姫 -A piece of blue glass moon-")),
            folders = listOf(steamFolder("STEINS;GATE"), steamFolder("月姫 A piece of blue glass moon")),
            "STEINS;GATE",
            "月姫 A piece of blue glass moon",
        )

    @Test
    fun usesTheIdWhenTheNameDiffers() =
        check(
            games = listOf(steam("1", "Alpha - A Long Subtitle"), steam("2", "Beta")),
            folders = listOf(steamFolder("alpha"), steamFolder("Beta"), steamFolder("other")),
            "alpha",
            "Beta",
            ids = mapOf("alpha" to setOf("480", "1"), "other" to setOf("3")),
        )

    @Test
    fun leavesOutWhatIsNotCertain() =
        check(
            games =
                listOf(
                    steam("1", "Alpha"),
                    steam("2", "Beta!"),
                    steam("3", "Beta"),
                    steam("4", "Gamma"),
                    steam("5", "!"),
                ),
            folders =
                listOf(
                    steamFolder("Alpha", "card"),
                    steamFolder("Alpha", "usb"),
                    steamFolder("Beta"),
                    steamFolder("g", "card"),
                    steamFolder("g", "usb"),
                    steamFolder("?"),
                ),
            null,
            null,
            null,
            null,
            null,
            ids = mapOf("g" to setOf("4")),
        )

    @Test
    fun keepsStoresApart() {
        val gog = InstalledGame(Store.GOG, "1", "Café Alpha")
        check(
            games = listOf(steam("1", "Beta"), gog),
            folders = listOf(GameFolder(Store.GOG, "Beta", "x"), GameFolder(Store.GOG, "Caf Alpha", "card/Caf Alpha")),
            null,
            "Caf Alpha",
            ids = mapOf("Beta" to setOf("1")),
        )
    }

    private fun steam(
        id: String,
        title: String,
    ) = InstalledGame(Store.STEAM, id, title)

    private fun steamFolder(
        name: String,
        drive: String = "card",
    ) = GameFolder(Store.STEAM, name, "$drive/$name")

    private fun check(
        games: List<InstalledGame>,
        folders: List<GameFolder>,
        vararg expected: String?,
        ids: Map<String, Set<String>> = emptyMap(),
    ) = runTest {
        val source =
            object : GameFolders {
                override suspend fun find() = folders

                override suspend fun steamIdsIn(folder: GameFolder) = ids[folder.name].orEmpty()
            }
        assertEquals(
            games.zip(expected) { game, name -> game.copy(folder = name?.let { "card/$it" }) },
            source.addTo(games),
        )
    }
}
