package io.github.martintt.vnpatchradar.patcher

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import kotlin.io.path.deleteExisting
import kotlin.io.path.exists
import kotlin.io.path.readBytes
import kotlin.io.path.readText
import kotlin.io.path.writeBytes
import kotlin.io.path.writeText
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class PatchInstallerTest {
    private val temp = Files.createTempDirectory("patcher")
    private val game = Files.createDirectory(temp.resolve("game"))
    private val storage = temp.resolve("storage")
    private val archive = temp.resolve("patch")
    private val installer = PatchInstaller(storage)

    init {
        game.put("game.exe", "program")
        game.put("Data/Script.xp3", "japanese")
        game.put("Data/voice.xp3", "voices")
    }

    private val original = game.content()

    @AfterTest
    fun clean() {
        temp.toFile().deleteRecursively()
    }

    private val files =
        arrayOf(
            "data/script.xp3" to "french",
            "data/fr/font.ttf" to "font",
            "readme.txt" to "",
            "data/VOICE.xp3" to "voices",
        )

    private val patched =
        original +
            mapOf("Data/Script.xp3" to "french", "Data/fr/" to null, "Data/fr/font.ttf" to "font", "readme.txt" to "")

    @Test
    fun installsAndUndoes() =
        listOf(zip(archive, *files), sevenZip(temp.resolve("7z"), *files)).forEach { file ->
            runBlocking {
                val plan = installer.plan(file, game)
                assertEquals(
                    listOf(
                        "Data/Script.xp3" to true,
                        "Data/fr/font.ttf" to false,
                        "readme.txt" to false,
                        "Data/voice.xp3" to true,
                    ),
                    plan.files.map { it.target to it.replaces },
                )
                assertEquals(original, game.content())

                val progress = mutableListOf<Pair<Long, Long>>()
                val patch =
                    installer.install(
                        plan,
                        "STEAM/id/1",
                        "r1",
                        "French",
                    ) { done, all -> progress += done to all }
                assertEquals(patched, game.content())
                assertEquals(16L to 16L, progress.last())
                assertEquals(listOf(patch), installer.installed())
                assertEquals(patch.copy(id = patch.id), PatchInstaller(storage).installed().single())

                assertEquals(UndoResult.Done, installer.undo(patch.id))
                assertEquals(original, game.content())
                assertEquals(emptyList(), installer.installed())
                assertEquals(setOf("lock"), storage.content().keys)
            }
        }

    @Test
    fun installsOnePartIntoAFolder() {
        zip(archive, "Patch/steam/a.txt" to "a", "Patch/gog/a.txt" to "b", "notes.txt" to "c")
        val plan = plan(Layout("Patch/steam", "data"))
        assertEquals(listOf("Data/a.txt"), plan.files.map { it.target })
        assertEquals(2, plan.skipped)
        install(plan)
        assertEquals(original + ("Data/a.txt" to "a"), game.content())
        assertFailsWith<PatchException.NothingToInstall> { plan(Layout("Patch/other")) }
    }

    @Test
    fun readsJapaneseNames() {
        zip(archive, "data/日本語ソ.txt" to "a", charset = "windows-31j")
        assertEquals("Data/日本語ソ.txt", plan().files.single().target)
        zip(archive, "data/日本語ソ.txt" to "a")
        assertEquals("Data/日本語ソ.txt", plan().files.single().target)
    }

    @Test
    fun refusesPathsOutsideTheGame() =
        listOf(
            "../evil.txt",
            "data/../../evil.txt",
            "..\\evil.txt",
            "/evil.txt",
            "C:/evil.txt",
            "C:evil.txt",
            "//server/evil.txt",
            "data/evil.txt:stream",
            "data/.. /evil.txt",
            "data/evil.",
            "nul",
            "data/COM1.txt",
            "a\u0000b",
            ".vn-patch-radar/x",
        ).forEach { path ->
            zip(archive, "fine.txt" to "a", path to "evil")
            assertFailsWith<PatchException.UnsafePath>(path) { plan() }
            assertEquals(original, game.content())
        }

    @Test
    fun refusesLinksOutOfTheGame() {
        val outside = Files.createDirectory(temp.resolve("outside"))
        val target = outside.put("file.txt", "mine")
        try {
            Files.createSymbolicLink(game.resolve("link"), outside)
            Files.createSymbolicLink(game.resolve("link.txt"), target)
        } catch (_: IOException) {
            // Windows only lets administrators and developers make links. CI runs this on Linux.
            return
        }
        listOf("link/file.txt", "link.txt").forEach { path ->
            zip(archive, path to "evil")
            assertFailsWith<PatchException.UnsafePath>(path) { plan() }
        }
    }

    @Test
    fun refusesConflicts() =
        listOf(
            listOf("data" to "a file"),
            listOf("game.exe/file" to "in a file"),
            listOf("new.txt" to "a", "NEW.txt" to "b"),
            listOf("new" to "a", "new/file" to "b"),
            listOf("new/file" to "b", "new" to "a"),
        ).forEach {
            zip(archive, *it.toTypedArray())
            assertFailsWith<PatchException.Conflict>("$it") { plan() }
        }

    @Test
    fun usesOneFolderForNamesThatDifferInCase() {
        zip(archive, "New/a.txt" to "a", "new/b.txt" to "b")
        assertEquals(listOf("New/a.txt", "New/b.txt"), plan().files.map { it.target })
    }

    @Test
    fun recognisesOtherFiles() {
        mapOf(
            "Rar!\u001a\u0007" to ArchiveFormat.RAR,
            "MZ program" to ArchiveFormat.EXE,
            "<html>" to null,
            "" to null,
        ).forEach { (start, format) ->
            archive.writeText(start)
            assertEquals(format, assertFailsWith<PatchException.UnsupportedFile> { plan() }.format)
        }
    }

    @Test
    fun recognisesPasswords() {
        sevenZip(archive, "a.txt" to "secret", password = "x")
        val error = assertFailsWith<PatchException> { install(plan()) }
        assertTrue(error is PatchException.PasswordProtected, "$error")
        assertEquals(original, game.content())
    }

    @Test
    fun noticesDamageAnywhere() =
        listOf(zip(archive, *files), sevenZip(temp.resolve("7z"), *files)).forEach { file ->
            val texts = files.map { it.second }
            val bytes = file.readBytes()
            for (index in bytes.indices) {
                file.writeBytes(bytes.copyOf().also { it[index] = (it[index].toInt() xor 0x55).toByte() })
                try {
                    // Damage to a name or a date cannot be noticed, but damage to the content is.
                    assertEquals(texts, readAll(file), "$file, byte $index")
                } catch (_: PatchException) {
                    // As it should be.
                }
            }
            for (length in bytes.indices) {
                file.writeBytes(bytes.copyOf(length))
                assertFailsWith<PatchException>("$file, $length bytes") { readAll(file) }
            }
        }

    private fun readAll(file: Path): List<String> =
        runBlocking {
            PatchArchive.open(file).use { archive ->
                buildList {
                    archive.read { entry, input ->
                        val output = ByteArrayOutputStream()
                        unpackTo(output, entry, input) { _, _ -> }
                        add(output.toString(Charsets.UTF_8.name()))
                    }
                }
            }
        }

    @Test
    fun damageLeavesTheGameAsItWas() =
        listOf(zip(archive, *files), sevenZip(temp.resolve("7z"), *files)).forEach { file ->
            val bytes = file.readBytes()
            // The first byte whose damage only shows while unpacking.
            bytes.indices.first { index ->
                file.writeBytes(bytes.copyOf().also { it[index] = (it[index].toInt() xor 0x55).toByte() })
                runCatching { plan(file = file) }.isSuccess && runCatching { readAll(file) }.isFailure
            }
            assertFailsWith<PatchException> { install(plan(file = file)) }
            assertEquals(original, game.content())
            assertEquals(setOf("lock"), storage.content().keys)
        }

    @Test
    fun noticesChangesAfterThePreview() {
        zip(archive, *files)
        val plan = plan()
        game.resolve("readme.txt").writeText("new")
        assertFailsWith<PatchException.PlanOutdated> { install(plan) }
    }

    @Test
    fun saysWhenTheGameHasThePatchAlready() {
        zip(archive, "data/voice.xp3" to "voices")
        assertFailsWith<PatchException.AlreadyThere> { install(plan()) }
        assertEquals(original, game.content())
        assertEquals(emptyList(), installer.installed())
    }

    @Test
    fun failureAtAnyStepLeavesTheGameAsItWas() {
        zip(archive, *files)
        val steps = countSteps { it.install(it.plan(archive, game), "g", "p", "t") }
        assertTrue(steps > 8)
        repeat(steps) { failing ->
            reset()
            var step = 0
            val fails = PatchInstaller(storage) { if (step++ == failing) throw IOException("step $failing") }
            val error =
                assertFailsWith<IOException> { runBlocking { fails.install(fails.plan(archive, game), "g", "p", "t") } }
            assertEquals("step $failing", error.message)
            assertEquals(original, game.content(), "step $failing")
            assertEquals(setOf("lock"), storage.content().keys, "step $failing")
        }
    }

    @Test
    fun crashAtAnyStepIsCleanedUpAtTheNextStart() {
        zip(archive, *files)
        atEachStep({ it.install(it.plan(archive, game), "g", "p", "t") }) { step ->
            assertEquals(emptyList(), runBlocking { installer.recover() })
            assertEquals(original, game.content(), "step $step")
            assertEquals(setOf("lock"), storage.content().keys, "step $step")
        }
    }

    @Test
    fun crashWhileUndoingIsFinishedAtTheNextStart() {
        zip(archive, *files)
        install(plan())
        atEachStep({ it.undo(1) }) { step ->
            assertEquals(emptyList(), runBlocking { installer.recover() })
            // Before the first step, nothing was decided yet.
            assertEquals(if (step == 0) patched else original, game.content(), "step $step")
        }
    }

    @Test
    fun crashWhileCleaningUpIsCleanedUpToo() {
        zip(archive, *files)
        val halfway = 9
        var step = 0
        val snapshot = temp.resolve("half")
        val copies = PatchInstaller(storage) { if (step++ == halfway) copyState(snapshot) }
        runBlocking { copies.install(copies.plan(archive, game), "g", "p", "t") }
        restoreState(snapshot)
        atEachStep({ it.recover() }) {
            assertEquals(emptyList(), runBlocking { installer.recover() })
            assertEquals(original, game.content(), "step $it")
        }
    }

    @Test
    fun undoCanBeRepeatedAfterAFailure() {
        zip(archive, *files)
        val patch = install(plan())
        var step = 0
        val fails = PatchInstaller(storage) { if (step++ == 2) throw IOException("in use") }
        assertFailsWith<IOException> { runBlocking { fails.undo(patch.id) } }
        assertEquals(listOf(patch.copy(halfUndone = true)), installer.installed())
        assertEquals(UndoResult.Done, undo(patch))
        assertEquals(original, game.content())
    }

    @Test
    fun cancellingPutsTheGameBack() {
        zip(archive, *files)
        runBlocking {
            lateinit var running: Job
            running =
                launch(start = CoroutineStart.LAZY) {
                    installer.install(installer.plan(archive, game), "g", "p", "t") { _, _ -> running.cancel() }
                }
            running.join()
            assertTrue(running.isCancelled)
        }
        assertEquals(original, game.content())
        assertEquals(setOf("lock"), storage.content().keys)
    }

    @Test
    fun undoLeavesFilesThatChangedSince() {
        zip(archive, *files)
        val patch = install(plan())
        game.put("Data/Script.xp3", "updated by Steam")
        game.put("Data/fr/save.dat", "mine")
        assertEquals(UndoResult.ChangedSince(listOf("Data/Script.xp3")), undo(patch))
        assertEquals("font", game.content()["Data/fr/font.ttf"])

        assertEquals(UndoResult.Done, undo(patch, leaveChanged = true))
        assertEquals(
            original + mapOf("Data/Script.xp3" to "updated by Steam", "Data/fr/" to null, "Data/fr/save.dat" to "mine"),
            game.content(),
        )
    }

    @Test
    fun undoWorksWhenFilesAreGone() {
        zip(archive, *files)
        val patch = install(plan())
        game.resolve("Data/Script.xp3").deleteExisting()
        game.resolve("readme.txt").deleteExisting()
        assertEquals(UndoResult.Done, undo(patch))
        assertEquals(original, game.content())
    }

    @Test
    fun patchesAreUndoneInReverseOrder() {
        val first = install(plan(file = zip(temp.resolve("1"), "data/script.xp3" to "french", "same.txt" to "same")))
        val second = install(plan(file = zip(temp.resolve("2"), "data/script.xp3" to "fixed")))
        val third = install(plan(file = zip(temp.resolve("3"), "SAME.txt" to "same", "more.txt" to "more")))
        assertEquals(UndoResult.CoveredBy(listOf(second, third)), undo(first))
        assertEquals(UndoResult.Done, undo(second))
        assertEquals("french", game.content()["Data/Script.xp3"])
        assertEquals(UndoResult.Done, undo(third))
        assertEquals(UndoResult.Done, undo(first))
        assertEquals(original, game.content())
        assertFailsWith<PatchException.NotInstalled> { undo(first) }
    }

    @Test
    fun undoChecksTheBackupFirst() {
        zip(archive, *files)
        val patch = install(plan())
        storage.resolve("${patch.id}/0").writeText("damaged")
        assertFailsWith<PatchException.BackupDamaged> { undo(patch) }
        assertEquals(patched, game.content())
        assertEquals(listOf(patch), installer.installed())
    }

    @Test
    fun undoNeedsTheGame() {
        zip(archive, *files)
        val patch = install(plan())
        game.toFile().deleteRecursively()
        assertFailsWith<PatchException.GameFolderMissing> { undo(patch) }
        assertFailsWith<PatchException.GameFolderMissing> { plan() }
        assertEquals(listOf(patch), installer.installed())
    }

    @Test
    fun waitsForNoOtherWindow() {
        zip(archive, *files)
        val plan = plan()
        Files.createDirectories(storage)
        FileChannel.open(storage.resolve("lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE).use { channel ->
            channel.lock()
            assertFailsWith<PatchException.Busy> { install(plan) }
        }
        install(plan)
    }

    /** Set by hand to try archives of real tools, each with the same files as in [files]. */
    @Test
    fun readsArchivesOfOtherTools() {
        val folder = System.getenv("PATCHER_ARCHIVES") ?: return
        Files.newDirectoryStream(Path.of(folder)).use { it.toList() }.forEach { file ->
            val patch = install(plan(file = file))
            assertEquals(patched, game.content(), "$file")
            undo(patch)
            assertEquals(original, game.content(), "$file")
        }
    }

    private val changedByProgram =
        original - "Data/voice.xp3" + mapOf("Data/Script.xp3" to "french", "fr/" to null, "fr/font.ttf" to "font")

    private fun actAsProgram() {
        game.put("Data/Script.xp3", "french")
        game.put("fr/font.ttf", "font")
        game.resolve("Data/voice.xp3").deleteExisting()
    }

    private suspend fun runProgram(
        installer: PatchInstaller,
        run: suspend () -> Unit = ::actAsProgram,
    ) = installer.installWith(game, "STEAM/id/1", "r1", "French") { run() }

    @Test
    fun undoesWhatAProgramChanged() =
        runBlocking {
            assertEquals(21, installer.sizeOf(game))
            val progress = mutableListOf<Pair<Long, Long>>()
            val changes =
                installer.installWith(
                    game,
                    "STEAM/id/1",
                    "r1",
                    "French",
                    null,
                    { done, all -> progress += done to all },
                ) {
                    // Everything is backed up by now.
                    assertEquals(21L to 21L, progress.last())
                    actAsProgram()
                }
            assertEquals(ProgramChanges(added = 1, replaced = 1, removed = 1), changes)
            assertEquals(changedByProgram, game.content())
            // Only the originals of the changed files are kept.
            assertEquals(4, storage.content().keys.count { !it.endsWith("/") })
            val patch = installer.installed().single()
            assertEquals("French", patch.title)
            assertEquals(UndoResult.Done, undo(patch))
            assertEquals(original, game.content())
            assertEquals(setOf("lock"), storage.content().keys)
        }

    @Test
    fun unpacksAnArchiveForItsProgram() {
        val patch = zip(temp.resolve("program.zip"), "Patcher.exe" to "MZ", "patch/a.xdelta" to "difference")

        suspend fun run(installer: PatchInstaller) =
            installer.installWith(game, "g", "p", "t", patch) { folder ->
                assertEquals("MZ", checkNotNull(folder).resolve("Patcher.exe").readText())
                assertEquals("difference", folder.resolve("patch/a.xdelta").readText())
                actAsProgram()
            }
        runBlocking { run(installer) }
        assertEquals(changedByProgram, game.content())
        assertEquals(emptyList(), storage.content().keys.filter { "unpacked" in it })
        assertEquals(UndoResult.Done, undo(installer.installed().single()))
        assertEquals(original, game.content())

        atEachStep({ run(it) }) { step ->
            runBlocking { installer.recover() }
            installer.installed().forEach { assertEquals(UndoResult.Done, undo(it), "step $step") }
            assertEquals(original, game.content(), "step $step")
            assertEquals(setOf("lock"), storage.content().keys, "step $step")
        }
    }

    @Test
    fun undoesAProgramThatWritesNamesInAnotherCase() =
        runBlocking {
            val changes =
                runProgram(installer) {
                    game.resolve("Data/Script.xp3").deleteExisting()
                    game.put("Data/SCRIPT.XP3", "french")
                }
            // Windows takes both names for the same file, Linux does not.
            val isSame = System.getProperty("os.name").startsWith("Windows")
            assertEquals(if (isSame) ProgramChanges(0, 1, 0) else ProgramChanges(1, 0, 1), changes)
            assertEquals(UndoResult.Done, undo(installer.installed().single()))
            assertEquals(original.mapKeys { it.key.lowercase() }, game.content().mapKeys { it.key.lowercase() })
        }

    @Test
    fun keepsNothingWhenAProgramChangedNothing() =
        runBlocking {
            assertEquals(null, runProgram(installer) {})
            assertEquals(emptyList(), installer.installed())
            assertEquals(setOf("lock"), storage.content().keys)
        }

    @Test
    fun failedProgramCanBeUndone() {
        assertFailsWith<IOException> {
            runBlocking {
                runProgram(installer) {
                    actAsProgram()
                    throw IOException("crash")
                }
            }
        }
        assertEquals(changedByProgram, game.content())
        assertEquals(UndoResult.Done, undo(installer.installed().single()))
        assertEquals(original, game.content())
    }

    @Test
    fun cancellingWhileAProgramRunsIsFinishedAtTheNextStart() {
        runBlocking {
            lateinit var running: Job
            running =
                launch(start = CoroutineStart.LAZY) {
                    runProgram(installer) {
                        actAsProgram()
                        running.cancel()
                        awaitCancellation()
                    }
                }
            running.join()
        }
        assertEquals(emptyList(), installer.installed())
        assertEquals(emptyList(), runBlocking { installer.recover() })
        assertEquals(changedByProgram, game.content())
        assertEquals(UndoResult.Done, undo(installer.installed().single()))
        assertEquals(original, game.content())
    }

    @Test
    fun cancellingTheBackupLeavesNothing() {
        runBlocking {
            lateinit var running: Job
            running =
                launch(start = CoroutineStart.LAZY) {
                    installer.installWith(game, "g", "p", "t", null, { _, _ -> running.cancel() }) { error("started") }
                }
            running.join()
        }
        assertEquals(setOf("lock"), storage.content().keys)
    }

    @Test
    fun crashAtAnyStepAroundAProgramCanBeUndone() =
        atEachStep({ runProgram(it) }) { step ->
            assertEquals(emptyList(), runBlocking { installer.recover() })
            installer.installed().forEach { assertEquals(UndoResult.Done, undo(it), "step $step") }
            assertEquals(original, game.content(), "step $step")
            assertEquals(setOf("lock"), storage.content().keys, "step $step")
        }

    private fun plan(
        layout: Layout = Layout(),
        file: Path = archive,
    ) = runBlocking { installer.plan(file, game, layout) }

    private fun install(plan: InstallPlan) = runBlocking { installer.install(plan, "STEAM/id/1", "r1", "French") }

    private fun undo(
        patch: InstalledPatch,
        leaveChanged: Boolean = false,
    ) = runBlocking { installer.undo(patch.id, leaveChanged) }

    private fun reset() {
        game.toFile().deleteRecursively()
        storage.toFile().deleteRecursively()
        original.forEach { (name, text) -> if (text != null) game.put(name, text) }
    }

    private fun countSteps(change: suspend (PatchInstaller) -> Unit): Int {
        var steps = 0
        runBlocking { change(PatchInstaller(storage) { steps++ }) }
        return steps
    }

    /** Runs the change once, and then [check] on a copy of how the disk was before each step, as after a crash. */
    private fun atEachStep(
        change: suspend (PatchInstaller) -> Unit,
        check: (Int) -> Unit,
    ) {
        var steps = 0
        runBlocking { change(PatchInstaller(storage) { copyState(temp.resolve("step${steps++}")) }) }
        assertTrue(steps > 0)
        repeat(steps) {
            restoreState(temp.resolve("step$it"))
            check(it)
        }
    }

    private fun copyState(to: Path) {
        game.toFile().copyRecursively(to.resolve("game").toFile())
        // Windows does not let the lock be read while it is held.
        storage.toFile().walk().onEnter { true }.filter { it.isFile && it.name != "lock" }.forEach {
            it.copyTo(to.resolve("storage").resolve(it.relativeTo(storage.toFile()).path).toFile())
        }
        Files.createDirectories(to.resolve("storage"))
    }

    private fun restoreState(from: Path) {
        game.toFile().deleteRecursively()
        storage.toFile().deleteRecursively()
        from.resolve("game").toFile().copyRecursively(game.toFile())
        from.resolve("storage").toFile().copyRecursively(storage.toFile())
        assertTrue(game.exists())
    }
}
