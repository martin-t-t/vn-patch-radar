package io.github.martintt.vnpatchradar.desktop.steam

import io.github.martintt.vnpatchradar.core.InstalledGame
import io.github.martintt.vnpatchradar.core.Store
import io.github.martintt.vnpatchradar.core.download.DownloadClient
import io.github.martintt.vnpatchradar.patcher.PatchInstaller
import io.github.martintt.vnpatchradar.patching.LocalPatching
import io.github.martintt.vnpatchradar.ui.PatchingException
import io.github.martintt.vnpatchradar.ui.PatchingProblem
import io.github.martintt.vnpatchradar.ui.ProgramResult
import io.github.martintt.vnpatchradar.ui.ProgramStep
import io.github.martintt.vnpatchradar.ui.UndoAnswer
import io.ktor.client.engine.java.Java
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.copyTo
import kotlin.io.path.createDirectories
import kotlin.io.path.div
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

class ProtonProgramsTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val root by lazy { temporary.root.toPath().toRealPath() }
    private val steam by lazy { (root / "steam").also { (it / "steamapps/common").createDirectories() } }
    private val card by lazy { root / "card" }
    private val folder by lazy { (card / "steamapps/common/A Game").createDirectories() }
    private val prefix by lazy { card / "steamapps/compatdata/10" }
    private val game by lazy { InstalledGame(Store.STEAM, "10", "Game", "$folder") }
    private val programs by lazy { ProtonPrograms { steam } }

    @Test
    fun buildsTheCommandLikeSteam() {
        onlyOnLinux()
        val proton = proton()
        val setup = root / "Setup.exe"
        assertEquals(listOf("$proton/proton", "waitforexitandrun", "$setup"), programs.commandFor(setup, game))

        val runtime = runtime()
        assertEquals(
            listOf("$runtime/_v2-entry-point", "--verb=waitforexitandrun", "--") +
                listOf("$proton/proton", "waitforexitandrun", "$setup"),
            programs.commandFor(setup, game),
        )
        assertEquals("Z:$folder".replace('/', '\\'), programs.folderFor(game, "Setup.exe"))
    }

    @Test
    fun explainsWhenItCannot() {
        onlyOnLinux()
        assertEquals(PatchingProblem.NO_PROTON, problemOf(game))
        proton()
        programs.folderFor(game, "Setup.exe")
        assertEquals(PatchingProblem.NO_PROTON, problemOf(game.copy(storeId = "11")))
        assertEquals(PatchingProblem.NOT_FROM_STEAM, problemOf(InstalledGame(Store.OTHER, null, "Other", "$folder")))
        assertEquals(PatchingProblem.GAME_MISSING, problemOf(game.copy(folder = null)))
    }

    @Test
    fun startsLinuxProgramsWithoutProton() {
        onlyOnLinux()
        assertEquals("Patcher-Linux", programs.choose(listOf("Patcher.exe", "Patcher-Linux")))
        assertEquals("Patcher.exe", programs.choose(listOf("Patcher.exe")))
        assertEquals("$folder", programs.folderFor(game, "Patcher-Linux"))
        val program = root / "Patcher-Linux"
        program.writeText("#!/bin/sh\necho french > result.txt\n")
        program.toFile().setExecutable(true)
        runBlocking { programs.run(program, game) }
        assertEquals("french\n", (root / "result.txt").readText())
    }

    /** In CI, with the real Proton and runtime. The installer changes the folder that is named in `target.txt`. */
    @Test
    fun runsARealInstaller() {
        val real = System.getenv("PROTON_TEST")?.let(Path::of)
        assumeTrue("Needs Proton", real != null)
        checkNotNull(real)
        // Written by Proton when the game first ran.
        prefix.createDirectories()
        (prefix / "pfx").createDirectories()
        (prefix / "config_info").writeText("1\n${real / "proton"}/files/share/fonts/\n")
        Files.createSymbolicLink(steam / "steamapps/common/Runtime", real / "runtime")
        listRuntime("Runtime", idOf(real / "proton"))
        listLibraries()
        (folder / "script.txt").writeText("japanese")
        (folder / "removed.txt").writeText("old")
        val downloads = (root / "Downloads").createDirectories()
        val setup = (real / "Setup.exe").copyTo(downloads / "My Setup.exe")
        (downloads / "target.txt").writeText(programs.folderFor(game, "Setup.exe"))

        val patching =
            LocalPatching(
                PatchInstaller(root / "installs"),
                DownloadClient(Java.create()),
                { downloads },
                { emptyList() },
                programs,
            )
        runBlocking {
            val ended = CompletableDeferred<Unit>()
            val result =
                patching.runProgram(
                    "$setup",
                    game,
                    "r1",
                    "French",
                    onStep = { if (it == ProgramStep.Ended) ended.complete(Unit) },
                    confirmDone = ended::await,
                )
            assertEquals(ProgramResult(added = 1, replaced = 1, removed = 1), result)
            assertEquals("french", (folder / "script.txt").readText())
            assertEquals("new", (folder / "data/new.txt").readText())

            assertEquals(UndoAnswer.Done, patching.undo(1, leaveChanged = false))
            assertEquals("japanese", (folder / "script.txt").readText())
            assertEquals("old", (folder / "removed.txt").readText())
            assertFalse((folder / "data").exists())
        }
    }

    private fun onlyOnLinux() = assumeTrue(!System.getProperty("os.name").startsWith("Windows"))

    private fun problemOf(game: InstalledGame) =
        assertFailsWith<PatchingException> {
            programs.folderFor(game, "Setup.exe")
        }.problem

    private fun proton(): Path {
        val proton = (steam / "steamapps/common/Proton 9.0 (Beta)").createDirectories()
        (proton / "proton").writeText("")
        (proton / "toolmanifest.vdf").writeText(
            """"manifest" { "commandline" "/proton %verb%" "require_tool_appid" "1628350" }""",
        )
        (prefix / "pfx").createDirectories()
        (prefix / "config_info").writeText("9.0-200\n$proton/files/share/fonts/\n$proton/files/lib/\n$steam\n123.4\n")
        return proton
    }

    private fun runtime(): Path {
        val runtime = (card / "steamapps/common/SteamLinuxRuntime_sniper").createDirectories()
        (runtime / "toolmanifest.vdf").writeText(
            """"manifest" { "commandline" "/_v2-entry-point --verb=%verb% --" }""",
        )
        (card / "steamapps/appmanifest_1628350.acf").writeText(
            """"AppState" { "appid" "1628350" "installdir" "SteamLinuxRuntime_sniper" }""",
        )
        listLibraries()
        return runtime
    }

    private fun listRuntime(
        folder: String,
        id: String,
    ) = (steam / "steamapps/appmanifest_$id.acf").writeText(
        """"AppState" { "appid" "$id" "installdir" "$folder" }""",
    )

    private fun idOf(proton: Path) =
        checkNotNull(
            Regex(""""require_tool_appid"\s+"(\d+)"""").find((proton / "toolmanifest.vdf").readText()),
        ).groupValues[1]

    private fun listLibraries() =
        (steam / "steamapps/libraryfolders.vdf").writeText(
            """"libraryfolders" { "0" { "path" "$steam" } "1" { "path" "$card" } }""",
        )
}
