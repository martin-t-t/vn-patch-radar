package io.github.martintt.vnpatchradar.patcher

import kotlinx.coroutines.runBlocking
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.readBytes
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** As DreamTrad packs its patches: its program for Windows and Linux, its tools, and the files in `patch/`. */
class DreamTradArchiveTest {
    private val temp = Files.createTempDirectory("dreamtrad")
    private val game = Files.createDirectory(temp.resolve("game"))
    private val installer = PatchInstaller(temp.resolve("storage"))

    private val program =
        arrayOf(
            "DT_patcheur-Windows.exe" to "MZ",
            "DT_patcheur-Linux" to "ELF",
            "tool/xdelta3.exe" to "MZ",
            "tool/xdelta3" to "ELF",
        )

    @AfterTest
    fun clean() {
        temp.toFile().deleteRecursively()
    }

    /** As for The Zodiac Trial, a game of Ren'Py. */
    @Test
    fun copiesThePatchFolderIntoTheGame() =
        runBlocking {
            game.put("ZodiacTrial.exe", "program")
            game.put("game/script.rpy", "english")
            game.put("game/gui/menu.png", "english")
            val archive =
                zip(
                    temp.resolve("DreamTrad_patch_Zodiac_Trial.zip"),
                    *program,
                    "patch/game/script.rpy" to "french",
                    "patch/game/gui/menu.png" to "french",
                    "patch/game/tl/new.rpy" to "new",
                )
            assertEquals(
                listOf("game/script.rpy", "game/gui/menu.png", "game/tl/new.rpy"),
                PatchArchive.open(archive).use { it.files.map(ArchiveFile::name) },
            )

            val suggestion = installer.suggest(archive, game)
            assertTrue(suggestion.isCertain)
            assertEquals(Layout(), suggestion.layout)
            val original = game.content()
            val installed = installer.install(installer.plan(archive, game), "STEAM/id/1", "r1", "French")
            assertEquals("french", game.content()["game/script.rpy"])
            assertEquals("new", game.content()["game/tl/new.rpy"])
            assertEquals(null, game.content()["DT_patcheur-Windows.exe"])

            installer.undo(installed.id, leaveChanged = false)
            assertEquals(original, game.content())
        }

    /** As for GNOSIA, whose program unpacks `patch/patch_data.zip` into the game. */
    @Test
    fun unpacksAZipFromThePatchFolderIntoTheGame() =
        runBlocking {
            game.put("GNOSIA_Data/resources.assets", "english")
            val inner = zip(temp.resolve("inner.zip"), "GNOSIA_Data/resources.assets" to "french")
            val archive = zipWith(temp.resolve("DreamTrad_Mirai_patch_GNOSIA.zip"), "patch/patch_data.zip" to inner)
            assertEquals(
                listOf("GNOSIA_Data/resources.assets"),
                PatchArchive.open(archive).use { it.files.map(ArchiveFile::name) },
            )

            val suggestion = installer.suggest(archive, game)
            assertTrue(suggestion.isCertain)
            installer.install(installer.plan(archive, game, suggestion.layout), "STEAM/id/2", "r2", "French")
            assertEquals("french", game.content()["GNOSIA_Data/resources.assets"])
        }

    /** PARANORMASIGHT puts its ZIP into a folder of the game, and copies the rest. */
    @Test
    fun unpacksAZipWhereItsProgramDoes() =
        runBlocking {
            val inner = zip(temp.resolve("inner.zip"), "aa/catalog.json" to "french")
            val archive =
                zipWith(
                    temp.resolve("DreamTrad_patch_PARANORMASIGHT.zip"),
                    "patch/StreamingAssets.zip" to inner,
                    "patch/PARANORMASIGHT_Data/sharedassets0.assets" to "french",
                )
            assertEquals(
                setOf(
                    "PARANORMASIGHT_Data/sharedassets0.assets",
                    "PARANORMASIGHT_Data/StreamingAssets/aa/catalog.json",
                ),
                PatchArchive.open(archive).use { it.files.map(ArchiveFile::name).toSet() },
            )
        }

    @Test
    fun leavesNoTemporaryFile() =
        runBlocking {
            val inner = zip(temp.resolve("inner.zip"), "a.txt" to "a")
            val archive = zipWith(temp.resolve("patch.zip"), "patch/patch_data.zip" to inner)
            val before = temporaryFiles()
            PatchArchive.open(archive).use { opened ->
                val read = mutableListOf<String>()
                opened.read { file, input -> read += file.name + "=" + input.readBytes().decodeToString() }
                assertEquals(listOf("a.txt=a"), read)
            }
            assertEquals(before, temporaryFiles())
        }

    /** As for the Nonary Games: only the program applies the differences. */
    @Test
    fun leavesDifferencesToItsProgram() =
        runBlocking {
            game.put("ze1.exe", "english")
            val archive = zip(temp.resolve("DreamTrad_patch.zip"), *program, "patch/ze1.exe.xdelta" to "delta")
            assertEquals(5, PatchArchive.open(archive).use { it.files.size })
            val error = assertFailsWith<PatchException.NeedsProgram> { installer.suggest(archive, game) }
            assertEquals(listOf("DT_patcheur-Windows.exe", "DT_patcheur-Linux"), error.programs)
        }

    /** Other patches with a folder `patch` are left alone. */
    @Test
    fun onlyRecognisesTheArchivesOfDreamTrad() {
        val archive = zip(temp.resolve("other.zip"), "patch/data.xp3" to "french", "setup.exe" to "MZ")
        assertEquals(
            listOf("patch/data.xp3", "setup.exe"),
            PatchArchive.open(archive).use { it.files.map(ArchiveFile::name) },
        )
    }

    private fun temporaryFiles() =
        Path.of(System.getProperty("java.io.tmpdir")).listDirectoryEntries("dreamtrad-*.zip").toSet()

    /** With the program, and files that are either text or another file. */
    private fun zipWith(
        file: Path,
        vararg files: Pair<String, Any>,
    ): Path {
        ZipArchiveOutputStream(file).use { zip ->
            (program.toList() + files).forEach { (name, content) ->
                zip.putArchiveEntry(ZipArchiveEntry(name))
                zip.write(if (content is Path) content.readBytes() else content.toString().encodeToByteArray())
                zip.closeArchiveEntry()
            }
        }
        return file
    }
}
