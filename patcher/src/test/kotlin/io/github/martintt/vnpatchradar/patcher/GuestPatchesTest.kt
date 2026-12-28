package io.github.martintt.vnpatchradar.patcher

import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import kotlin.io.path.absolutePathString
import kotlin.io.path.copyTo
import kotlin.io.path.createDirectories
import kotlin.io.path.deleteExisting
import kotlin.io.path.div
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.io.path.writeBytes
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GuestPatchesTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val root by lazy { temporary.root.toPath().toRealPath() }
    private val game by lazy { (root / "a game").createDirectories() }
    private val folder by lazy { root / "Downloads" / "VN Patches" }

    /** Wine shows the files of Linux as drive Z. */
    private fun windows(path: Path) = (if (WINE == null) "" else "Z:") + path.absolutePathString().replace('/', '\\')

    /** Installers need a place without spaces, which a drive always is. */
    private val plainGame by lazy { (root / "game").createDirectories() }

    private val patches by lazy {
        GuestPatches({ folder }, listOf(root / "missing", game, plainGame).map(::windows))
    }

    private fun prepare(
        file: Path,
        title: String = "French",
    ) = runBlocking { patches.prepare(file, "A Game: Ω!", "steam:1", "r1", title) }

    private fun run(
        patch: GuestPatch,
        script: String,
    ): GuestStatus {
        assumeTrue("Needs Windows or Wine", ON_WINDOWS || WINE != null)
        val file = folder / patch.folder / script
        val command = listOfNotNull(WINE, "cmd", "/c", windows(file))
        val output = root / "output.txt"
        val process =
            ProcessBuilder(command)
                .redirectErrorStream(true)
                // Not a pipe, because background programs of Wine would keep it open.
                .redirectOutput(output.toFile())
                .redirectInput(ProcessBuilder.Redirect.from((root / "empty").also { it.writeText("") }.toFile()))
                .apply { environment()["VNPR_TEST"] = "1" }
                .start()
        val ended = process.waitFor(1, TimeUnit.MINUTES)
        if (!ended) process.destroyForcibly()
        println(output.toFile().readText())
        assertTrue(ended, "The script did not end")
        return patches.find(patch.id)!!.status
    }

    @Test
    fun putsFilesIntoTheGameAndTakesThemOut() {
        game.put("data/script.xp3", "japanese")
        game.put("game.exe", "program")
        game.put("game.exe.unpacked.exe", "unpacked")
        val before = game.content()
        val names = arrayOf("My patch/data/script.xp3", "My patch/data/new & (more)/a.xp3", "My patch/game.exe")
        val file = zip(root / "p.zip", *names.map { it to "french" }.toTypedArray(), "My patch/読.txt" to "read")

        val patch = prepare(file)
        assertEquals("1-A-Game", patch.folder)
        assertEquals(GuestStatus.WAITING, patch.status)
        assertNull(patch.program)
        assertFalse(patch.mayBeInstalled)

        assertEquals(GuestStatus.INSTALLED, run(patch, "install.bat"))
        assertTrue(patches.find(1)!!.mayBeInstalled)
        listOf("data/script.xp3", "data/new & (more)/a.xp3", "game.exe", "game.exe.unpacked.exe").forEach {
            assertEquals("french", (game / it).readText(), it)
        }
        assertFailsWith<PatchException.AlreadyThere> { prepare(file) }
        // It stays installed, and the backup stays that of the game.
        assertEquals(GuestStatus.INSTALLED, run(patch, "install.bat"))

        assertEquals(GuestStatus.UNDONE, run(patch, "undo.bat"))
        assertEquals(before, game.content().filterKeys { !it.startsWith("data/new") })
        assertFalse(patches.find(1)!!.mayBeInstalled)
    }

    @Test
    fun undoesOnlyTheRightGame() {
        game.put("a.xp3", "japanese")
        val patch = prepare(zip(root / "p.zip", "a.xp3" to "french"))
        run(patch, "install.bat")
        val marker = game / "vn-patch-radar-${patch.folder}.txt"
        marker.deleteExisting()
        assertEquals(GuestStatus.UNDO_NO_GAME, run(patch, "undo.bat"))
        assertEquals("french", (game / "a.xp3").readText())
        assertTrue(patches.find(1)!!.mayBeInstalled)
    }

    @Test
    fun addsFilesToAGameThatHasNoneOfThem() {
        game.put("game.exe", "program")
        val patch = prepare(zip(root / "p.zip", "Patch v1/patch.xp3" to "french", "Patch v1/extra/b.xp3" to "b"))
        assertEquals(GuestStatus.ONLY_ADDED, run(patch, "install.bat"))
        assertEquals("french", (game / "patch.xp3").readText())
        assertEquals("b", (game / "extra/b.xp3").readText())
        assertEquals(GuestStatus.UNDONE, run(patch, "undo.bat"))
        assertFalse((game / "patch.xp3").exists())
    }

    @Test
    fun saysWhenThereIsNoGame() {
        val patch = prepare(zip(root / "p.zip", "a.xp3" to "french"))
        game.deleteExisting()
        plainGame.deleteExisting()
        assertEquals(GuestStatus.NO_GAME, run(patch, "install.bat"))
    }

    /** The tool of the test only works for the original, like the real one does. */
    @Test
    fun changesFilesWithTheToolOfThePatch() {
        game.put("data.bin", "japanese")
        game.put("game.exe", "unpacked")
        game.put("game.exe.original.exe", "japanese")
        val before = game.content()
        val patch = prepareDifferences("data.bin", "game.exe")
        assertEquals(GuestStatus.INSTALLED, run(patch, "install.bat"))
        listOf("data.bin", "game.exe", "game.exe.original.exe").forEach {
            assertEquals("french", (game / it).readText().trim(), it)
        }
        assertEquals(GuestStatus.UNDONE, run(patch, "undo.bat"))
        assertEquals(before, game.content())
    }

    @Test
    fun putsEverythingBackWhenOneFileDoesNotFit() {
        game.put("data.bin", "japanese")
        game.put("other.bin", "another version")
        val before = game.content()
        val patch = prepareDifferences("data.bin", "other.bin")
        assertEquals(GuestStatus.FAILED, run(patch, "install.bat"))
        assertEquals(before, game.content())
        assertFalse(patches.find(1)!!.mayBeInstalled)
    }

    @Test
    fun doesNotRunCommandsInNames() {
        val name = "a&mkdir stolen&b.dat"
        game.put(name, "japanese")
        val patch = prepareDifferences(name)
        assertEquals(GuestStatus.INSTALLED, run(patch, "install.bat"))
        assertEquals("french", (game / name).readText().trim())
        assertEquals(
            emptyList(),
            root
                .toFile()
                .walk()
                .filter { it.name == "stolen" }
                .toList(),
        )
        assertFalse(java.io.File("stolen").exists())
    }

    /** Uses a script instead of the tool, because there is no real one to test with. */
    private fun prepareDifferences(vararg names: String): GuestPatch {
        val files = names.map { "patch/$it.xdelta" to "french" }.toTypedArray()
        val patch = prepare(zip(root / "p.zip", "Patcher.exe" to "MZ", "tool/xdelta3.exe" to "MZ", *files))
        assertNull(patch.program)
        assertEquals("xdelta3.exe", patch.tool)
        val own = folder / patch.folder
        (own / "patch/tool/fake.bat").writeText(
            "@findstr /b /c:japanese %4 >nul || exit /b 1\r\n@copy /b /y %5 %6 >nul\r\n@exit /b 0\r\n",
        )
        val script = own / "install.bat"
        val call = "\"%HERE%patch\\tool\\xdelta3.exe\""
        assertTrue(call in script.readText())
        script.writeText(script.readText().replace(call, "call \"%HERE%patch\\tool\\fake.bat\""))
        return patch
    }

    @Test
    fun startsTheProgramOfAPatch() {
        game.deleteExisting()
        plainGame.put("a.txt", "japanese")
        plainGame.put("my data/b (1).txt", "japanese")
        val before = plainGame.content()
        val file = root / "Setup French.exe"
        file.writeText("MZ")
        val patch = prepare(file)
        assertEquals("Setup French.exe", patch.program)
        // Any program that ends by itself.
        val windows =
            System.getenv("SystemRoot")?.let(Path::of)
                ?: Path.of(System.getProperty("user.home"), ".wine", "drive_c", "windows")
        assumeTrue("Needs Windows or Wine", ON_WINDOWS || WINE != null)
        val system = windows / "system32" / "whoami.exe"
        system.copyTo(folder / patch.folder / "patch/setup.exe", overwrite = true)
        assertEquals(GuestStatus.INSTALLED, run(patch, "install.bat"))
        plainGame.put("a.txt", "french")
        plainGame.put("my data/b (1).txt", "french")
        assertEquals(GuestStatus.UNDONE, run(patch, "undo.bat"))
        assertEquals(before, plainGame.content())
    }

    @Test
    fun choosesHowToInstall() {
        val zeroEscape =
            workFor(
                listOf("patch/a.bin.xdelta", "patch/a.exe.xdelta", "tool/xdelta3", "tool/xdelta3.exe", "Patcher.exe"),
            )
        assertIs<GuestWork.Files>(zeroEscape)
        assertEquals("tool/xdelta3.exe", zeroEscape.tool)
        assertNull(zeroEscape.fallback)
        assertEquals("Setup.exe", assertIs<GuestWork.Program>(workFor(listOf("Setup.exe", "readme.txt"))).path)
        assertEquals("Patcher.exe", assertIs<GuestWork.Program>(workFor(listOf("Patcher.exe", "a.bsdiff"))).path)
        assertFailsWith<PatchException.NeedsProgram> { workFor(listOf("a.bin.xdelta")) }
        assertFailsWith<PatchException.UnsupportedName> { workFor(listOf("読.xp3")) }
        assertFailsWith<PatchException.UnsupportedName> { workFor(listOf("100%.xp3")) }
    }

    @Test
    fun leavesNothingBehindWhenItFails() {
        val file = root / "p.zip"
        file.writeBytes(byteArrayOf('P'.code.toByte(), 'K'.code.toByte(), 3, 4, 0, 0))
        assertFailsWith<PatchException> { prepare(file) }
        assertFailsWith<PatchException.UnsafePath> { prepare(zip(root / "q.zip", "../a.xp3" to "x")) }
        assertEquals(emptyMap(), folder.content())
        // One that was never installed makes room for the next.
        prepare(zip(root / "r.zip", "a.xp3" to "x"))
        prepare(zip(root / "r.zip", "a.xp3" to "x"), "Another")
        assertEquals(listOf("Another"), patches.all().map { it.title })
    }

    private companion object {
        val ON_WINDOWS = System.getProperty("os.name").startsWith("Windows")

        /** In CI, the program that starts Wine. */
        val WINE: String? = System.getenv("WINE_TEST")
    }
}
