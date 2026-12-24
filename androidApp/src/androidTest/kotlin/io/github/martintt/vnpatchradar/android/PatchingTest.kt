package io.github.martintt.vnpatchradar.android

import android.os.ParcelFileDescriptor
import androidx.test.platform.app.InstrumentationRegistry
import io.github.martintt.vnpatchradar.core.InstalledGame
import io.github.martintt.vnpatchradar.core.Store
import io.github.martintt.vnpatchradar.core.download.DownloadClient
import io.github.martintt.vnpatchradar.core.download.DownloadableFile
import io.github.martintt.vnpatchradar.core.gamenative.ExportFile
import io.github.martintt.vnpatchradar.core.gamenative.ExportFolderContent
import io.github.martintt.vnpatchradar.core.gamenative.GameNativeDetector
import io.github.martintt.vnpatchradar.patcher.GuestPatches
import io.github.martintt.vnpatchradar.patcher.PatchInstaller
import io.github.martintt.vnpatchradar.patching.GameNativeFolders
import io.github.martintt.vnpatchradar.patching.LocalPatching
import io.github.martintt.vnpatchradar.ui.FileAccess
import io.github.martintt.vnpatchradar.ui.InstalledPatchInfo
import io.github.martintt.vnpatchradar.ui.PatchPlace
import io.github.martintt.vnpatchradar.ui.UndoAnswer
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import kotlinx.coroutines.runBlocking
import org.apache.commons.compress.archivers.sevenz.SevenZOutputFile
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Patches a game on a simulated SD card, whose files belong to another app as those of GameNative do. */
class PatchingTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val storage = DeviceStorage(context)
    private val installs = context.filesDir.resolve("test-installs")
    private val saved = mutableListOf<File>()
    private lateinit var card: String

    private val game get() = "$card/GameNative/Steam/steamapps/common/alpha"

    @Before
    fun insertCard() {
        shell("sm set-virtual-disk true")
        val disk = waitFor("the disk") { shell("sm list-disks").lines().firstOrNull { it.startsWith("disk:") } }
        shell("sm partition $disk public")
        val id =
            waitFor("the SD card") {
                shell("sm list-volumes public").lines().firstOrNull { " mounted " in it }?.substringAfterLast(' ')
            }
        card = "/storage/$id"
        waitFor("the folder of the SD card") { card.takeIf { path -> storage.volumes().any { "$it" == path } } }

        shell("mkdir -p $game/game/lib")
        write("$game/.download_complete", "")
        write("$game/game/script.rpy", "japanese")
        write("$game/game/lib/steam_appid.txt", "10")
    }

    @After
    fun removeCard() {
        shell("sm set-virtual-disk false")
        installs.deleteRecursively()
        saved.forEach { it.deleteRecursively() }
    }

    /** One test, because Android stops the app, and so the tests, when the access is taken away again. */
    @Test
    fun patchesAGameOnceItHasAccess() =
        runBlocking {
            assertEquals(FileAccess.MISSING, storage.access())
            assertNull(findGame().folder)
            downloadsForGameNative()

            shell("appops set ${context.packageName} MANAGE_EXTERNAL_STORAGE allow")
            assertEquals(FileAccess.ALLOWED, storage.access())
            prepareForGameNative()
            check("zip", zip())
            check("7z", sevenZ())
        }

    /** Other apps, and so the file picker of GameNative, have to see the file. */
    private suspend fun downloadsForGameNative() {
        val archive = zip()
        val patching =
            LocalPatching(
                PatchInstaller(installs.toPath()),
                DownloadClient(MockEngine { respond(archive) }),
                storage::downloads,
                storage::volumes,
            )
        val link = DownloadableFile("Alpha: The Novel - test.zip", "https://example.com/patch", archive.size.toLong())
        val file = patching.download(link) { _, _ -> }
        saved += File(file.path)
        assertEquals("Alpha_ The Novel - test.zip", file.name)
        assertContains(shell("ls -l /sdcard/Download"), " ${archive.size} ")
        assertContains(shell("ls /sdcard/Download"), file.name)
    }

    /** For a game on the internal storage, which only GameNative can change: the patch waits in the downloads. */
    private suspend fun prepareForGameNative() {
        val archive = zip()
        val guests = storage.downloads().resolve(LocalPatching.GUESTS)
        val patching =
            LocalPatching(
                PatchInstaller(installs.toPath()),
                DownloadClient(MockEngine { respond(archive) }),
                storage::downloads,
                storage::volumes,
                guests = GuestPatches { guests },
                guestsAllowed = { storage.access() == FileAccess.ALLOWED },
            )
        assertTrue(patching.canPrepare)
        val link = DownloadableFile("vn-patch-radar-guest.zip", "https://example.com/patch", archive.size.toLong())
        val file = patching.download(link) { _, _ -> }
        saved += File(file.path)
        val game = InstalledGame(Store.STEAM, "10", "Alpha")

        val patch = patching.prepare(file.path, game, "r1", "French") {}
        val folder = guests.resolve(patch.place.last()).toFile()
        saved += folder
        assertEquals(listOf(LocalPatching.GUESTS, "1-Alpha"), patch.place)
        assertEquals("french", folder.resolve("patch/French/game/script.rpy").readText())
        // As GameNative sees it. The shell command cannot quote the space in the name of the folder.
        val listed = shell("ls -R /sdcard/Download").substringAfter("${LocalPatching.GUESTS}/1-Alpha:\n")
        assertContains(listed.substringBefore("\n\n").lines(), "install.bat")
    }

    /** Downloads, installs and undoes the patch. */
    private suspend fun check(
        extension: String,
        archive: ByteArray,
    ) {
        installs.deleteRecursively()
        val folder = checkNotNull(findGame().folder)
        assertEquals(game, folder)

        val patching =
            LocalPatching(
                PatchInstaller(installs.toPath()),
                DownloadClient(MockEngine { respond(archive) }),
                storage::downloads,
                storage::volumes,
            )
        val link =
            DownloadableFile("vn-patch-radar-test.$extension", "https://example.com/patch", archive.size.toLong())
        val file = patching.download(link) { _, _ -> }
        saved += File(file.path)
        assertContains(patching.browse(null).entries, file)

        val suggestion = patching.suggest(file.path, folder)
        assertEquals(PatchPlace("French"), suggestion.place)
        val preview = patching.preview(file.path, folder, suggestion.place)
        patching.install(preview, "STEAM/id/10", "r1", "French") {}
        assertEquals("french", shell("cat $game/game/script.rpy"))
        assertEquals("new", shell("cat $game/game/tl/new.rpy"))
        assertEquals(listOf(InstalledPatchInfo(1, "STEAM/id/10", "r1", "French")), patching.installed())
        assertEquals(emptyList(), patching.recover())

        assertEquals(UndoAnswer.Done, patching.undo(1, leaveChanged = false))
        assertEquals("japanese", shell("cat $game/game/script.rpy"))
        assertEquals(
            listOf(".download_complete", "game", "game/lib", "game/lib/steam_appid.txt", "game/script.rpy"),
            File(game)
                .walk()
                .drop(1)
                .map { it.relativeTo(File(game)).path }
                .sorted()
                .toList(),
        )
    }

    /** Its folder has another name, so it is found by its ID. */
    private suspend fun findGame() =
        GameNativeDetector(
            { ExportFolderContent.Files(listOf(ExportFile("Alpha - The Novel.steam", "10"))) },
            GameNativeFolders { storage.gameRoots() },
        ).detectInstalledGames().games.single().also { assertEquals(Store.STEAM, it.store) }

    private val patchFiles = mapOf("French/game/script.rpy" to "french", "French/game/tl/new.rpy" to "new")

    private fun zip() =
        ByteArrayOutputStream()
            .also { bytes ->
                ZipOutputStream(bytes).use { zip ->
                    patchFiles.forEach { (name, text) ->
                        zip.putNextEntry(ZipEntry(name))
                        zip.write(text.encodeToByteArray())
                    }
                }
            }.toByteArray()

    private fun sevenZ(): ByteArray {
        val file = File.createTempFile("test", ".7z", context.cacheDir)
        SevenZOutputFile(file).use { archive ->
            patchFiles.forEach { (name, text) ->
                val entry = archive.createArchiveEntry(file, name).apply { size = text.length.toLong() }
                archive.putArchiveEntry(entry)
                archive.write(text.encodeToByteArray())
                archive.closeArchiveEntry()
            }
        }
        return file.readBytes().also { file.delete() }
    }

    /** As another app. The shell command has no quotes or redirection, so the text goes through its input. */
    private fun write(
        path: String,
        text: String,
    ) {
        val (output, input) = instrumentation.uiAutomation.executeShellCommandRw("tee $path")
        ParcelFileDescriptor.AutoCloseOutputStream(input).use { it.write(text.encodeToByteArray()) }
        ParcelFileDescriptor.AutoCloseInputStream(output).use { it.readBytes() }
    }

    private fun shell(command: String): String {
        val output = instrumentation.uiAutomation.executeShellCommand(command)
        return ParcelFileDescriptor
            .AutoCloseInputStream(output)
            .use { it.readBytes() }
            .decodeToString()
            .trimEnd('\n')
    }

    private fun <T : Any> waitFor(
        what: String,
        find: () -> T?,
    ): T {
        repeat(60) {
            find()?.let { return it }
            Thread.sleep(500)
        }
        throw AssertionError("Never saw $what. ${shell("sm list-disks")} ${shell("sm list-volumes all")}")
    }
}
