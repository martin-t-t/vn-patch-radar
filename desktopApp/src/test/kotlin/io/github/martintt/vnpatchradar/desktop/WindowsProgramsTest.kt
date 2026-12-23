package io.github.martintt.vnpatchradar.desktop

import io.github.martintt.vnpatchradar.core.InstalledGame
import io.github.martintt.vnpatchradar.core.Store
import io.github.martintt.vnpatchradar.ui.PatchingException
import io.github.martintt.vnpatchradar.ui.PatchingProblem
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** Starts a small program that is compiled with what every Windows has. */
class WindowsProgramsTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val compiler = File("C:/Windows/Microsoft.NET/Framework64/v4.0.30319/csc.exe")
    private val game by lazy { InstalledGame(Store.STEAM, "1", "Game", "${temporary.root}") }

    @Before
    fun onlyOnWindows() = assumeTrue(compiler.exists())

    @Test
    fun startsAProgramAndWaitsForIt() {
        val source = temporary.newFile("setup.cs")
        source.writeText(
            """
            class Setup {
                static void Main() {
                    System.Threading.Thread.Sleep(1000);
                    System.IO.File.WriteAllText("result.txt", "done");
                }
            }
            """.trimIndent(),
        )
        val folder = temporary.newFolder("with space")
        val program = folder.resolve("My Setup.exe")
        val compiling = ProcessBuilder("$compiler", "/nologo", "/target:winexe", "/out:$program", "$source").start()
        assertEquals(0, compiling.waitFor(), compiling.inputStream.bufferedReader().readText())

        runBlocking { WindowsPrograms.run(program.toPath(), game) }
        assertEquals("done", folder.resolve("result.txt").readText())
        assertEquals("${temporary.root}", WindowsPrograms.folderFor(game, "Setup.exe"))
    }

    @Test
    fun saysWhenItDoesNotStart() {
        val missing = temporary.root.toPath().resolve("gone.exe")
        val problem = assertFailsWith<PatchingException> { runBlocking { WindowsPrograms.run(missing, game) } }
        assertEquals(PatchingProblem.NOT_STARTED, problem.problem)
    }
}
