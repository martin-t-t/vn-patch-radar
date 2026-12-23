package io.github.martintt.vnpatchradar.patching

import io.github.martintt.vnpatchradar.core.InstalledGame
import io.github.martintt.vnpatchradar.core.Store
import io.github.martintt.vnpatchradar.core.download.DownloadClient
import io.github.martintt.vnpatchradar.patcher.PatchInstaller
import io.github.martintt.vnpatchradar.ui.PatchingException
import io.github.martintt.vnpatchradar.ui.PatchingProblem
import io.github.martintt.vnpatchradar.ui.ProgramResult
import io.github.martintt.vnpatchradar.ui.ProgramStep
import io.github.martintt.vnpatchradar.ui.UndoAnswer
import io.ktor.client.engine.java.Java
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.nio.file.Path
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.io.path.div
import kotlin.io.path.readText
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
                override fun folderFor(
                    game: InstalledGame,
                    program: String,
                ) = "$folder"

                override suspend fun run(
                    program: Path,
                    game: InstalledGame,
                ) = program()
            }
        val setup = temporary.root.resolve("Setup.exe").also { it.writeText("MZ 1234") }
        val patching = patchingWith(runner)
        return runBlocking {
            patching.runProgram("$setup", game, "r1", "French", {
                if (it !is ProgramStep.BackingUp) steps += it
            }, confirm)
        }
    }

    private fun patchingWith(runner: ProgramRunner): LocalPatching {
        val root = temporary.root.toPath()
        val installer = PatchInstaller(root.resolve("installs"))
        return LocalPatching(installer, DownloadClient(Java.create()), { root }, { emptyList() }, runner)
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
    fun runsTheProgramInAnArchive() {
        val archive = temporary.newFile("patch.zip")
        ZipOutputStream(archive.outputStream()).use { zip ->
            listOf("patch/a.txt.xdelta", "tool/xdelta3.exe", "French Patcher.exe").forEach {
                zip.putNextEntry(ZipEntry(it))
                zip.write("content of $it".encodeToByteArray())
            }
        }
        val runner =
            object : ProgramRunner {
                override fun folderFor(
                    game: InstalledGame,
                    program: String,
                ) = "$folder"

                override suspend fun run(
                    program: Path,
                    game: InstalledGame,
                ) {
                    assertEquals("content of French Patcher.exe", program.readText())
                    assertEquals("content of patch/a.txt.xdelta", (program.parent / "patch/a.txt.xdelta").readText())
                    folder.resolve("a.txt").writeText("new")
                }
            }
        val patching = patchingWith(runner)
        runBlocking {
            val problem = assertFailsWith<PatchingException> { patching.suggest("$archive", "$folder") }
            assertEquals(PatchingProblem.PROGRAM, problem.problem)
            assertEquals("French Patcher.exe", patching.inspectProgram("$archive", game).inArchive)

            val ended = CompletableDeferred<Unit>()
            val onStep = { step: ProgramStep -> if (step == ProgramStep.Ended) ended.complete(Unit) }
            val result = patching.runProgram("$archive", game, "r1", "French", { onStep(it) }, ended::await)
            assertEquals(ProgramResult(added = 0, replaced = 1, removed = 0), result)
            assertEquals(listOf("a.txt"), folder.list()?.toList())
            assertEquals(UndoAnswer.Done, patching.undo(1, leaveChanged = false))
            assertEquals("old", folder.resolve("a.txt").readText())
        }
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
