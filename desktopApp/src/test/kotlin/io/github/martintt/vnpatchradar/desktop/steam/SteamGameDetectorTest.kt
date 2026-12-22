package io.github.martintt.vnpatchradar.desktop.steam

import io.github.martintt.vnpatchradar.core.DetectionProblem
import io.github.martintt.vnpatchradar.core.DetectionResult
import io.github.martintt.vnpatchradar.core.InstalledGame
import io.github.martintt.vnpatchradar.core.Store
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.createDirectory
import kotlin.io.path.div
import kotlin.io.path.readBytes
import kotlin.io.path.writeBytes
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals

class SteamGameDetectorTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val steam by lazy { library("steam") }
    private val card by lazy { library("card") }

    @Test
    fun findsGamesInEveryLibrary() {
        listLibraries(steam, card)
        install(steam, "10", "Zeta")
        install(card, "20", "alpha")

        assertEquals(DetectionResult(listOf(game("20", "alpha"), game("10", "Zeta"))), detect())
    }

    @Test
    fun listsOnlyFullyInstalledGames() {
        listLibraries(steam)
        listOf("4", "6", "518", "516", "2", "1026", "1538").forEach { install(steam, it, "Flags $it", flags = it) }

        assertEquals(setOf("4", "6", "518", "516"), detect().games.map { it.storeId }.toSet())
    }

    @Test
    fun leavesOutTools() {
        listLibraries(steam)
        install(steam, "10", "Game")
        install(steam, "228980", "Steamworks Common Redistributables")
        install(steam, "99", "Proton 99.0")
        (steam / "steamapps/common/Proton 99.0").createDirectories().resolve("toolmanifest.vdf").writeText("")

        assertEquals(listOf(game("10", "Game")), detect().games)
    }

    @Test
    fun damagedFilesDoNotHideOtherGames() {
        listLibraries(steam)
        install(steam, "10", "Game")
        val cutOff = (steam / "steamapps/appmanifest_20.acf").apply { writeText("\"AppState\" { \"appid\" \"2") }
        val empty = (steam / "steamapps/appmanifest_30.acf").apply { writeText("") }

        val result = detect()

        assertEquals(listOf(game("10", "Game")), result.games)
        assertEquals(setOf(unreadable(cutOff), unreadable(empty)), result.problems.toSet())
    }

    @Test
    fun damagedLibraryListStillShowsTheMainLibrary() {
        val list = (steam / "steamapps/libraryfolders.vdf").apply { writeText("\"libraryfolders\" {") }
        install(steam, "10", "Game")

        assertEquals(DetectionResult(listOf(game("10", "Game")), listOf(unreadable(list))), detect())
    }

    @Test
    fun missingLibraryListStillShowsTheMainLibrary() {
        install(steam, "10", "Game")

        assertEquals(DetectionResult(listOf(game("10", "Game"))), detect())
    }

    @Test
    fun reportsLibrariesThatAreGone() {
        val gone = steam.resolveSibling("gone")
        listLibraries(steam, gone)
        install(steam, "10", "Game")

        assertEquals(
            DetectionResult(listOf(game("10", "Game")), listOf(DetectionProblem.LibraryNotFound(gone.toString()))),
            detect(),
        )
    }

    @Test
    fun reportsMissingSteam() {
        val detector = SteamGameDetector({ null }, Dispatchers.Unconfined)

        assertEquals(
            DetectionResult(emptyList(), listOf(DetectionProblem.LauncherNotFound)),
            runBlocking { detector.detectInstalledGames() },
        )
    }

    @Test
    fun listsNonSteamGamesOfEveryUserOnce() {
        install(steam, "10", "Game")
        addShortcuts("1", "Umineko", "Higurashi")
        addShortcuts("2", "Umineko")
        // What Steam writes when there are none.
        addShortcuts("3")

        val shortcuts = listOf("Higurashi", "Umineko").map { InstalledGame(Store.OTHER, null, it) }
        assertEquals(DetectionResult(listOf(game("10", "Game")) + shortcuts), detect())
    }

    @Test
    fun findsTheFolderOfGames() {
        val folder = (steam / "steamapps/common/Game").createDirectories()
        install(steam, "10", "Game")
        install(steam, "20", "Without folder")
        install(steam, "30", "..")
        val program = (steam / "Umineko").createDirectories().resolve("game.exe").apply { writeText("") }
        val launcher = (steam / "launcher").apply { writeText("") }
        addShortcuts("1", "Umineko", program = "\"$program\"")
        addShortcuts("2", "Launcher", program = "$launcher")

        assertEquals(
            mapOf(
                "Game" to "$folder",
                "Without folder" to null,
                ".." to null,
                "Umineko" to "${program.parent}",
                "Launcher" to null,
            ),
            detect().games.associate { it.title to it.folder },
        )
    }

    @Test
    fun damagedShortcutsDoNotHideOtherGames() {
        install(steam, "10", "Game")
        val file = addShortcuts("1", "Umineko").apply { writeBytes(readBytes().copyOf(20)) }

        assertEquals(DetectionResult(listOf(game("10", "Game")), listOf(unreadable(file))), detect())
    }

    @Test
    fun looksAgainOnEveryCall() {
        val detector = SteamGameDetector({ steam }, Dispatchers.Unconfined)
        assertEquals(0, runBlocking { detector.detectInstalledGames() }.games.size)

        install(steam, "10", "Game")

        assertEquals(1, runBlocking { detector.detectInstalledGames() }.games.size)
    }

    private fun detect() = runBlocking { SteamGameDetector({ steam }, Dispatchers.Unconfined).detectInstalledGames() }

    private fun library(name: String): Path =
        (temporary.root.toPath() / name).createDirectory().also { (it / "steamapps").createDirectory() }

    private fun listLibraries(vararg libraries: Path) {
        val entries =
            libraries.withIndex().joinToString("\n") { (index, path) ->
                "\"$index\" { \"path\" \"${path.toString().replace("\\", "\\\\")}\" }"
            }
        (steam / "steamapps/libraryfolders.vdf").writeText("\"libraryfolders\"\n{\n$entries\n}\n")
    }

    private fun addShortcuts(
        user: String,
        vararg titles: String,
        program: String = "\"C:/no/game.exe\"",
    ): Path {
        val entries =
            titles.withIndex().joinToString("") { (index, title) ->
                "\u0000$index\u0000\u0002appid\u0000abcd\u0001AppName\u0000$title\u0000" +
                    "\u0001Exe\u0000$program\u0000\u0000tags\u0000\u00010\u0000VN\u0000\b\b"
            }
        val folder = (steam / "userdata/$user/config").createDirectories()
        return (folder / "shortcuts.vdf").apply { writeText("\u0000shortcuts\u0000$entries\b\b") }
    }

    private fun install(
        library: Path,
        id: String,
        name: String,
        flags: String = "4",
    ) = (library / "steamapps/appmanifest_$id.acf").writeText(
        """
        "AppState"
        {
        	"appid"		"$id"
        	"name"		"$name"
        	"StateFlags"		"$flags"
        	"installdir"		"$name"
        }
        """.trimIndent(),
    )

    private fun game(
        id: String,
        title: String,
    ) = InstalledGame(Store.STEAM, id, title)

    private fun unreadable(path: Path) = DetectionProblem.Unreadable(path.toString())
}
