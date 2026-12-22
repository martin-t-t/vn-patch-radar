package io.github.martintt.vnpatchradar.desktop

import com.sun.jna.platform.win32.KnownFolders
import com.sun.jna.platform.win32.Shell32Util
import com.sun.jna.platform.win32.Win32Exception
import io.github.martintt.vnpatchradar.core.download.DownloadClient
import io.github.martintt.vnpatchradar.core.download.DownloadException
import io.github.martintt.vnpatchradar.core.download.DownloadSource
import io.github.martintt.vnpatchradar.core.download.DownloadableFile
import io.github.martintt.vnpatchradar.patcher.ArchiveFormat
import io.github.martintt.vnpatchradar.patcher.InstallPlan
import io.github.martintt.vnpatchradar.patcher.Layout
import io.github.martintt.vnpatchradar.patcher.PatchException
import io.github.martintt.vnpatchradar.patcher.PatchInstaller
import io.github.martintt.vnpatchradar.patcher.UndoResult
import io.github.martintt.vnpatchradar.ui.FileEntry
import io.github.martintt.vnpatchradar.ui.FolderListing
import io.github.martintt.vnpatchradar.ui.InstalledPatchInfo
import io.github.martintt.vnpatchradar.ui.PatchPlace
import io.github.martintt.vnpatchradar.ui.PatchPreview
import io.github.martintt.vnpatchradar.ui.PatchingException
import io.github.martintt.vnpatchradar.ui.PatchingProblem
import io.github.martintt.vnpatchradar.ui.PatchingService
import io.github.martintt.vnpatchradar.ui.PlaceSuggestion
import io.github.martintt.vnpatchradar.ui.UndoAnswer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.nio.file.Path
import java.time.Instant
import java.time.ZoneId
import kotlin.coroutines.cancellation.CancellationException
import kotlin.io.path.exists
import kotlin.io.path.isDirectory
import kotlin.io.path.readLines

/** Lets the screens use the [PatchInstaller], and look for files on this computer. */
internal class DesktopPatching(
    private val installer: PatchInstaller,
    private val client: DownloadClient,
    private val downloads: () -> Path = ::downloadFolder,
    private val places: () -> List<Path> = ::storagePlaces,
) : PatchingService {
    override suspend fun recover() = translating { installer.recover() }

    override suspend fun installed() =
        translating {
            withContext(Dispatchers.IO) { installer.installed() }.map {
                InstalledPatchInfo(it.id, it.gameKey, it.patchId, it.title, it.halfUndone)
            }
        }

    override suspend fun browse(folder: String?) =
        translating {
            withContext(Dispatchers.IO) {
                if (folder == PLACES) listPlaces() else list(folder?.let(Path::of) ?: downloads())
            }
        }

    private fun listPlaces() =
        FolderListing(
            "This device",
            parent = null,
            (listOf(downloads()) + places()).distinct().filter { it.isDirectory() }.map {
                FileEntry(it.toString(), it.toString(), isFolder = true)
            },
        )

    private fun list(folder: Path): FolderListing {
        // Null when it is gone or may not be read.
        val files =
            folder.toFile().listFiles() ?: throw PatchingException(PatchingProblem.FOLDER_UNREADABLE, folder.toString())
        val (folders, others) = files.filterNot { it.isHidden }.partition { it.isDirectory }
        val archives = others.filter { it.extension.lowercase() in EXTENSIONS }.sortedByDescending { it.lastModified() }
        return FolderListing(
            folder.fileName?.toString() ?: folder.toString(),
            folder.parent?.toString() ?: PLACES,
            archives.map(::toEntry) +
                folders.sortedBy { it.name.lowercase() }.map { FileEntry(it.name, it.path, isFolder = true) },
        )
    }

    private fun toEntry(file: File) = FileEntry(file.name, file.path, isFolder = false, file.length(), dateOf(file))

    private fun dateOf(file: File) =
        Instant
            .ofEpochMilli(file.lastModified())
            .atZone(ZoneId.systemDefault())
            .toLocalDate()
            .toString()

    override fun newDownloads() = newDownloads(downloads, EXTENSIONS, ::toEntry)

    override suspend fun findFiles(source: DownloadSource) = translating { client.findFiles(source) }

    override suspend fun download(
        file: DownloadableFile,
        onProgress: (Long, Long?) -> Unit,
    ) = translating { toEntry(saveDownload(client, file, downloads(), onProgress)) }

    override suspend fun suggest(
        file: String,
        gameFolder: String,
    ) = translating {
        with(installer.suggest(Path.of(file), Path.of(gameFolder))) {
            PlaceSuggestion(PatchPlace(layout.archiveFolder, layout.gameFolder), isCertain, archiveFolders, gameFolders)
        }
    }

    override suspend fun preview(
        file: String,
        gameFolder: String,
        place: PatchPlace,
    ) = translating {
        val plan = installer.plan(Path.of(file), Path.of(gameFolder), Layout(place.archiveFolder, place.gameFolder))
        val (replaced, added) = plan.files.partition { it.replaces }
        PatchPreview(added.map { it.target }, replaced.map { it.target }, plan.skipped, plan)
    }

    override suspend fun install(
        preview: PatchPreview,
        gameKey: String,
        patchId: String,
        title: String,
        onProgress: (Float) -> Unit,
    ) = translating {
        installer.install(preview.plan as InstallPlan, gameKey, patchId, title) { done, total ->
            onProgress(if (total == 0L) 1f else done.toFloat() / total)
        }
        Unit
    }

    override suspend fun undo(
        id: Int,
        leaveChanged: Boolean,
    ): UndoAnswer =
        translating {
            when (val result = installer.undo(id, leaveChanged)) {
                UndoResult.Done -> UndoAnswer.Done
                is UndoResult.ChangedSince -> UndoAnswer.Changed(result.files)
                is UndoResult.CoveredBy -> UndoAnswer.Covered(result.patches.map { it.title })
            }
        }

    private suspend fun <T> translating(work: suspend () -> T): T =
        try {
            work()
        } catch (e: PatchingException) {
            throw e
        } catch (e: Exception) {
            throw when {
                e.isIncomplete -> PatchingException(PatchingProblem.NOT_PUT_BACK, e.message, e)
                e is PatchException -> toProblem(e)
                e is DownloadException -> toProblem(e)
                e is CancellationException -> e
                else -> PatchingException(PatchingProblem.FILES, e.message, e)
            }
        }

    /** The installer adds the second error when the game could not be put back. */
    private val Throwable.isIncomplete get() =
        generateSequence(this) {
            it.cause
        }.take(5).any { it.suppressed.isNotEmpty() }

    private fun toProblem(e: DownloadException): PatchingException {
        val problem =
            when (e) {
                is DownloadException.Interrupted -> PatchingProblem.NOT_CONNECTED
                is DownloadException.Throttled -> PatchingProblem.SITE_BUSY
                is DownloadException.Refused -> PatchingProblem.SITE_REFUSED
            }
        return PatchingException(problem, e.message, e)
    }

    private fun toProblem(e: PatchException): PatchingException {
        val (problem, detail) =
            when (e) {
                is PatchException.UnsupportedFile -> {
                    when (e.format) {
                        ArchiveFormat.RAR -> PatchingProblem.RAR
                        ArchiveFormat.EXE -> PatchingProblem.PROGRAM
                        else -> PatchingProblem.UNKNOWN_FILE
                    } to null
                }

                is PatchException.PasswordProtected -> {
                    PatchingProblem.PASSWORD to null
                }

                is PatchException.UnsupportedCompression -> {
                    PatchingProblem.COMPRESSION to null
                }

                is PatchException.DamagedArchive -> {
                    PatchingProblem.DAMAGED to null
                }

                is PatchException.UnsafePath -> {
                    PatchingProblem.UNSAFE to e.path
                }

                is PatchException.Conflict -> {
                    PatchingProblem.CONFLICT to e.path
                }

                is PatchException.NothingToInstall -> {
                    PatchingProblem.NOTHING_TO_INSTALL to null
                }

                is PatchException.AlreadyThere -> {
                    PatchingProblem.ALREADY_THERE to null
                }

                is PatchException.GameFolderMissing -> {
                    PatchingProblem.GAME_MISSING to null
                }

                is PatchException.NotEnoughSpace -> {
                    PatchingProblem.NO_SPACE to "${e.missingBytes / 1_000_000 + 1} MB"
                }

                is PatchException.PlanOutdated -> {
                    PatchingProblem.OUTDATED to null
                }

                is PatchException.BackupDamaged -> {
                    PatchingProblem.BACKUP_DAMAGED to e.path
                }

                is PatchException.Busy -> {
                    PatchingProblem.BUSY to null
                }

                is PatchException.NotInstalled -> {
                    PatchingProblem.NOT_INSTALLED to null
                }
            }
        return PatchingException(problem, detail, e)
    }

    private companion object {
        /** Stands for the list of drives and other places. */
        const val PLACES = ""

        /** The last two cannot be installed yet, but choosing one tells why. */
        val EXTENSIONS = setOf("zip", "7z", "rar", "exe")
    }
}

private val IS_WINDOWS = System.getProperty("os.name").startsWith("Windows")

private fun downloadFolder(): Path {
    val home = Path.of(System.getProperty("user.home"))
    val folder =
        if (IS_WINDOWS) {
            try {
                Shell32Util.getKnownFolderPath(KnownFolders.FOLDERID_Downloads)?.let(Path::of)
            } catch (_: Win32Exception) {
                null
            }
        } else {
            val config = System.getenv("XDG_CONFIG_HOME")?.ifBlank { null }?.let(Path::of) ?: home.resolve(".config")
            linuxDownloadFolder(config.resolve("user-dirs.dirs"), home)
        }
    return listOfNotNull(folder, home.resolve("Downloads")).firstOrNull { it.isDirectory() } ?: home
}

/** Its name depends on the language of the system. */
internal fun linuxDownloadFolder(
    settings: Path,
    home: Path,
): Path? {
    val lines =
        try {
            if (settings.exists()) settings.readLines() else return null
        } catch (_: IOException) {
            return null
        }
    val value = lines.firstNotNullOfOrNull { Regex("""\s*XDG_DOWNLOAD_DIR="(.+)"\s*""").matchEntire(it) } ?: return null
    return Path.of(value.groupValues[1].replace("\$HOME", home.toString()))
}

/** The home folder and all drives. On the Deck, SD cards are one or two levels below `/run/media`. */
private fun storagePlaces(): List<Path> {
    val media =
        File("/run/media").takeUnless { IS_WINDOWS }?.listFiles().orEmpty().flatMap {
            listOf(it) +
                it.listFiles().orEmpty()
        }
    return listOf(Path.of(System.getProperty("user.home"))) +
        (media.filter { it.isDirectory } + File.listRoots()).map { it.toPath() }
}
