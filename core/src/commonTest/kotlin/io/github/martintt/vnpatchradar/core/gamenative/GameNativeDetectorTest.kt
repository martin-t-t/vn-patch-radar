package io.github.martintt.vnpatchradar.core.gamenative

import io.github.martintt.vnpatchradar.core.DetectionProblem
import io.github.martintt.vnpatchradar.core.DetectionResult
import io.github.martintt.vnpatchradar.core.InstalledGame
import io.github.martintt.vnpatchradar.core.Store
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class GameNativeDetectorTest {
    @Test
    fun readsSteamGames() =
        check(
            files("Saya no Uta.steam" to "702050", "Fate_stay night 1.5.steam" to "2396980\n"),
            games(
                InstalledGame(Store.STEAM, "2396980", "Fate_stay night 1.5"),
                InstalledGame(Store.STEAM, "702050", "Saya no Uta"),
            ),
        )

    @Test
    fun keepsOnlyPublicIdsOfOtherStores() =
        check(
            files("A.gog" to "1343222065", "B.gog" to "0", "C.epic" to "12", "D.amazon" to "7"),
            games(
                InstalledGame(Store.GOG, "1343222065", "A"),
                InstalledGame(Store.GOG, null, "B"),
                InstalledGame(Store.EPIC, null, "C"),
                InstalledGame(Store.AMAZON, null, "D"),
            ),
        )

    @Test
    fun ignoresOtherFiles() =
        check(
            files("A.steam" to "10", "A.pcgame" to "10", "notes.txt" to "hello", "steam" to "1", ".nomedia" to ""),
            games(InstalledGame(Store.STEAM, "10", "A")),
        )

    @Test
    fun reportsInvalidFilesButKeepsTheOthers() =
        check(
            files("A.steam" to "10", "B.steam" to "", "C.steam" to "0", "D.steam" to "abc", "E.steam" to null),
            DetectionResult(
                listOf(InstalledGame(Store.STEAM, "10", "A")),
                listOf("B", "C", "D", "E").map { DetectionProblem.Unreadable("$it.steam") },
            ),
        )

    @Test
    fun tellsFolderProblemsApart() {
        check(ExportFolderContent.NotChosen, problem(DetectionProblem.FolderNotChosen))
        check(ExportFolderContent.AccessLost, problem(DetectionProblem.FolderAccessLost))
        check(files(), problem(DetectionProblem.FolderEmpty))
        check(files("notes.txt" to "hello"), problem(DetectionProblem.FolderEmpty))
    }

    private fun check(
        content: ExportFolderContent,
        expected: DetectionResult,
    ) = runTest { assertEquals(expected, GameNativeDetector({ content }).detectInstalledGames()) }

    private fun files(vararg files: Pair<String, String?>) =
        ExportFolderContent.Files(files.map { (name, content) -> ExportFile(name, content) })

    private fun games(vararg games: InstalledGame) = DetectionResult(games.toList())

    private fun problem(problem: DetectionProblem) = DetectionResult(emptyList(), listOf(problem))
}
