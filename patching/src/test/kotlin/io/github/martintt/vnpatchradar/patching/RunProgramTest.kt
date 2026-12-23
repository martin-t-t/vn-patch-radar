package io.github.martintt.vnpatchradar.patching

import io.github.martintt.vnpatchradar.core.InstalledGame
import io.github.martintt.vnpatchradar.core.Store
import io.github.martintt.vnpatchradar.core.download.DownloadClient
import io.github.martintt.vnpatchradar.patcher.PatchInstaller
import io.github.martintt.vnpatchradar.ui.PatchingException
import io.github.martintt.vnpatchradar.ui.PatchingProblem
import io.github.martintt.vnpatchradar.ui.ProgramResult
import io.github.martintt.vnpatchradar.ui.ProgramStep
import io.ktor.client.engine.java.Java
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class RunProgramTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val folder by lazy { temporary.newFolder("game").also { it.resolve("a.txt").writeText("old") } }
    private val game by lazy { InstalledGame(Store.STEAM, "1", "Game", "$folder") }
    private val steps = mutableListOf<ProgramStep>()

    private fun run(
        confirm: suspend () -> Unit,
        program: suspend () -> Unit,
    ): ProgramResult? {
        val runner =
            object : ProgramRunner {
                override fun folderFor(game: InstalledGame) = "$folder"

                override suspend fun run(
                    program: Path,
                    game: InstalledGame,
                ) = program()
            }
        val root = temporary.root.toPath()
        val installer = PatchInstaller(root.resolve("installs"))
        val patching = LocalPatching(installer, DownloadClient(Java.create()), { root }, { emptyList() }, runner)
        return runBlocking {
            patching.runProgram("$root/Setup.exe", game, "r1", "French", {
                if (it !is ProgramStep.BackingUp) steps += it
            }, confirm)
        }
    }

    @Test
    fun goesOnWhenOnlyTheUserNoticesTheEnd() {
        val result =
            run(confirm = {}) {
                folder.resolve("a.txt").writeText("new")
                awaitCancellation()
            }
        // The user may be faster than the program here, but what it did is never lost.
        assertEquals(ProgramStep.Comparing, steps.last())
        assertEquals(folder.resolve("a.txt").readText() == "new", result != null)
    }

    @Test
    fun tellsWhenItDoesNotStart() {
        val problem =
            assertFailsWith<PatchingException> {
                run(confirm = { awaitCancellation() }) { throw PatchingException(PatchingProblem.NOT_STARTED) }
            }
        assertEquals(PatchingProblem.NOT_STARTED, problem.problem)
    }
}
