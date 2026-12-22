package io.github.martintt.vnpatchradar.desktop

import io.github.martintt.vnpatchradar.core.download.DownloadClient
import io.github.martintt.vnpatchradar.patcher.PatchInstaller
import io.github.martintt.vnpatchradar.ui.InstalledPatchInfo
import io.github.martintt.vnpatchradar.ui.PatchPlace
import io.github.martintt.vnpatchradar.ui.PatchingException
import io.github.martintt.vnpatchradar.ui.PatchingProblem
import io.github.martintt.vnpatchradar.ui.UndoAnswer
import io.ktor.client.engine.java.Java
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.nio.file.Path
import java.nio.file.attribute.FileTime
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.io.path.createDirectories
import kotlin.io.path.div
import kotlin.io.path.exists
import kotlin.io.path.outputStream
import kotlin.io.path.readText
import kotlin.io.path.setLastModifiedTime
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

class DesktopPatchingTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val root by lazy { temporary.root.toPath() }
    private val downloads by lazy { (root / "Downloads").createDirectories() }
    private val game by lazy { (root / "game/data").createDirectories().parent }
    private val patching by lazy {
        DesktopPatching(
            PatchInstaller(root / "installs"),
            DownloadClient(Java.create()),
            { downloads },
            { listOf(root, downloads, root / "gone") },
        )
    }

    @Test
    fun installsAndUndoes() =
        runBlocking {
            (game / "data/script.txt").writeText("japanese")
            val file = zip("patch.zip", "French/data/script.txt" to "french", "French/data/new.txt" to "new")

            val suggestion = patching.suggest("$file", "$game")
            assertEquals(PatchPlace("French"), suggestion.place)
            val preview = patching.preview("$file", "$game", suggestion.place)
            assertEquals(listOf("data/new.txt") to listOf("data/script.txt"), preview.added to preview.replaced)
            val progress = mutableListOf<Float>()
            patching.install(preview, "STEAM/1", "r1", "French") { progress += it }

            assertEquals(1f, progress.last())
            assertEquals("french", (game / "data/script.txt").readText())
            assertEquals(listOf(InstalledPatchInfo(1, "STEAM/1", "r1", "French")), patching.installed())
            assertEquals(emptyList(), patching.recover())

            (game / "data/new.txt").writeText("changed")
            assertEquals(UndoAnswer.Changed(listOf("data/new.txt")), patching.undo(1, leaveChanged = false))
            (game / "data/new.txt").writeText("new")
            assertEquals(UndoAnswer.Done, patching.undo(1, leaveChanged = false))
            assertEquals("japanese", (game / "data/script.txt").readText())
            assertFalse((game / "data/new.txt").exists())
        }

    @Test
    fun explainsWhatIsWrong() {
        assertEquals(
            PatchingProblem.PROGRAM,
            problemOf { patching.suggest("${file("setup.exe", "MZ 123456")}", "$game") },
        )
        assertEquals(
            PatchingProblem.UNKNOWN_FILE,
            problemOf { patching.suggest("${file("a.zip", "<html>")}", "$game") },
        )
        assertEquals(PatchingProblem.FILES, problemOf { patching.suggest("${downloads / "gone.zip"}", "$game") })
        val evil = zip("evil.zip", "../evil.txt" to "")
        assertEquals(PatchingProblem.UNSAFE, problemOf { patching.suggest("$evil", "$game") })
        assertEquals(PatchingProblem.GAME_MISSING, problemOf { patching.suggest("$evil", "$root/none") })
        assertEquals(PatchingProblem.FOLDER_UNREADABLE, problemOf { patching.browse("$root/none") })
    }

    @Test
    fun listsPatchFilesFirstAndNewestFirst() =
        runBlocking {
            file("old.zip", "").setLastModifiedTime(FileTime.fromMillis(0))
            file("new.7z", "12345")
            file("photo.jpg", "")
            (downloads / "b").createDirectories()
            (downloads / "A").createDirectories()

            val listing = patching.browse(null)
            assertEquals("Downloads", listing.name)
            assertEquals(listOf("new.7z", "old.zip", "A", "b"), listing.entries.map { it.name })
            assertEquals(5, listing.entries.first().size)
            assertEquals("$root", listing.parent)
        }

    @Test
    fun everyFolderLeadsUpToTheListOfPlaces() =
        runBlocking {
            var listing = patching.browse(null)
            repeat(50) { listing = patching.browse(listing.parent ?: return@repeat) }
            assertEquals("This device", listing.name)
            assertEquals(listOf("$downloads", "$root"), listing.entries.map { it.path })
        }

    @Test
    fun findsTheDownloadFolderOnLinux() {
        val settings = root / "user-dirs.dirs"
        assertEquals(null, linuxDownloadFolder(settings, Path.of("/home/me")))
        settings.writeText(
            "# comment\nXDG_DESKTOP_DIR=\"\$HOME/Bureau\"\nXDG_DOWNLOAD_DIR=\"\$HOME/T\u00e9l\u00e9chargements\"\n",
        )
        assertEquals(Path.of("/home/me/T\u00e9l\u00e9chargements"), linuxDownloadFolder(settings, Path.of("/home/me")))
    }

    private fun problemOf(work: suspend () -> Unit) =
        assertFailsWith<PatchingException> { runBlocking { work() } }.problem

    private fun file(
        name: String,
        text: String,
    ) = (downloads / name).apply { writeText(text) }

    private fun zip(
        name: String,
        vararg files: Pair<String, String>,
    ) = (downloads / name).also { path ->
        ZipOutputStream(path.outputStream()).use { zip ->
            files.forEach { (name, text) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.encodeToByteArray())
            }
        }
    }
}
