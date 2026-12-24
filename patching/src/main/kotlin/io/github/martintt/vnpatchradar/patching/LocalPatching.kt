package io.github.martintt.vnpatchradar.patching

import io.github.martintt.vnpatchradar.core.InstalledGame
import io.github.martintt.vnpatchradar.core.download.DownloadClient
import io.github.martintt.vnpatchradar.core.download.DownloadException
import io.github.martintt.vnpatchradar.core.download.DownloadSource
import io.github.martintt.vnpatchradar.core.download.DownloadableFile
import io.github.martintt.vnpatchradar.patcher.ArchiveFormat
import io.github.martintt.vnpatchradar.patcher.GuestPatch
import io.github.martintt.vnpatchradar.patcher.GuestPatches
import io.github.martintt.vnpatchradar.patcher.GuestStatus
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
import io.github.martintt.vnpatchradar.ui.PreparedPatch
import io.github.martintt.vnpatchradar.ui.PreparedStatus
import io.github.martintt.vnpatchradar.ui.ProgramInfo
import io.github.martintt.vnpatchradar.ui.ProgramResult
import io.github.martintt.vnpatchradar.ui.ProgramStep
import io.github.martintt.vnpatchradar.ui.UndoAnswer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.nio.file.Path
import java.nio.file.Paths
import java.time.Instant
import java.time.ZoneId
import kotlin.coroutines.cancellation.CancellationException
import kotlin.io.path.isDirectory

/**
 * Lets the screens use the [PatchInstaller], and look for files on this device.
 *
 * @param downloads the folder where browsers save files.
 * @param programs null where Windows programs cannot run.
 * @param guests for games that only GameNative can change, or null on other devices.
 * @param guestsAllowed whether this app may write to the downloads, and GameNative may read there.
 * @param places other folders to start looking from, such as drives.
 */
class LocalPatching(
    private val installer: PatchInstaller,
    private val client: DownloadClient,
    private val downloads: () -> Path,
    private val places: () -> List<Path>,
    private val programs: ProgramRunner? = null,
    private val guests: GuestPatches? = null,
    private val guestsAllowed: () -> Boolean = { true },
) : PatchingService {
    override suspend fun recover() = translating { installer.recover() }

    override suspend fun installed() =
        translating {
            withContext(Dispatchers.IO) {
                installer.installed().map {
                    InstalledPatchInfo(it.id, it.gameKey, it.patchId, it.title, it.halfUndone)
                } +
                    guestPatches().filter { it.mayBeInstalled }.map {
                        val isHalf = it.status == GuestStatus.UNDO_FAILED || it.status == GuestStatus.WAITING
                        // The other ones are never below zero.
                        InstalledPatchInfo(-it.id, it.gameKey, it.patchId, it.title, isHalf)
                    }
            }
        }

    private fun guestPatches() = guests?.takeIf { guestsAllowed() }?.all().orEmpty()

    override val canPrepare get() = guests != null && guestsAllowed()

    override suspend fun prepare(
        file: String,
        game: InstalledGame,
        patchId: String,
        title: String,
        onProgress: (Float) -> Unit,
    ) = translating {
        val guests = guests ?: throw PatchingException(PatchingProblem.GAME_MISSING)
        withContext(Dispatchers.IO) {
            toPrepared(
                guests.prepare(Paths.get(file), game.title, game.key, patchId, title) { done, total ->
                    onProgress(if (total == 0L) 1f else done.toFloat() / total)
                },
            )
        }
    }

    override suspend fun prepared(id: Int) =
        translating { withContext(Dispatchers.IO) { guestPatches().find { it.id == id }?.let(::toPrepared) } }

    private fun toPrepared(patch: GuestPatch) =
        PreparedPatch(
            patch.id,
            listOf(GUESTS, patch.folder),
            patch.program,
            patch.tool,
            PreparedStatus.valueOf(patch.status.name),
        )

    private fun undoGuest(id: Int): UndoAnswer {
        val patch = guestPatches().find { it.id == id } ?: throw PatchingException(PatchingProblem.NOT_INSTALLED)
        return if (patch.mayBeInstalled) UndoAnswer.InGameNative(toPrepared(patch)) else UndoAnswer.Done
    }

    override suspend fun browse(folder: String?) =
        translating {
            withContext(Dispatchers.IO) {
                if (folder == PLACES) listPlaces() else list(folder?.let(Paths::get) ?: downloads())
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
            upFrom(folder),
            archives.map(::toEntry) +
                folders
                    // Android keeps some from every app, such as Android/data, also with access to all files.
                    .filter { it.listFiles() != null }
                    .sortedBy { it.name.lowercase() }
                    .map { FileEntry(it.name, it.path, isFolder = true) },
        )
    }

    /** Android lets no app open the folder above a drive, such as /storage/emulated, so a drive leads to the places. */
    private fun upFrom(folder: Path): String {
        val parent = folder.parent
        return when {
            parent == null || folder in places() -> PLACES
            parent.toFile().listFiles() == null -> PLACES
            else -> parent.toString()
        }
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
        with(installer.suggest(Paths.get(file), Paths.get(gameFolder))) {
            PlaceSuggestion(PatchPlace(layout.archiveFolder, layout.gameFolder), isCertain, archiveFolders, gameFolders)
        }
    }

    override suspend fun preview(
        file: String,
        gameFolder: String,
        place: PatchPlace,
    ) = translating {
        val plan = installer.plan(Paths.get(file), Paths.get(gameFolder), Layout(place.archiveFolder, place.gameFolder))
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

    override suspend fun inspectProgram(
        file: String,
        game: InstalledGame,
    ) = translating {
        val runner = programs ?: throw PatchingException(PatchingProblem.PROGRAM)
        val inArchive = programIn(file, game, runner)
        ProgramInfo(
            runner.folderFor(game, inArchive ?: file),
            installer.sizeOf(folderOf(game)),
            inArchive?.substringAfterLast('/'),
        )
    }

    /** Null when the [file] is a program itself. */
    private suspend fun programIn(
        file: String,
        game: InstalledGame,
        runner: ProgramRunner,
    ): String? =
        try {
            installer.suggest(Paths.get(file), folderOf(game))
            // Its files are to be copied.
            throw PatchingException(PatchingProblem.OUTDATED)
        } catch (e: PatchException.NeedsProgram) {
            runner.choose(e.programs) ?: throw PatchingException(PatchingProblem.NEEDS_TOOL, cause = e)
        } catch (e: PatchException.UnsupportedFile) {
            if (e.format == ArchiveFormat.EXE) null else throw e
        }

    /** Windows warns about programs from the internet, also when they come out of an archive. */
    private fun keepOrigin(
        archive: String,
        program: Path,
    ) {
        try {
            val origin = File("$archive:Zone.Identifier").readBytes()
            File("$program:Zone.Identifier").writeBytes(origin)
        } catch (_: IOException) {
            // Only files that were downloaded with a browser on Windows have it.
        }
    }

    private fun folderOf(game: InstalledGame) =
        Paths.get(game.folder ?: throw PatchingException(PatchingProblem.GAME_MISSING))

    override suspend fun runProgram(
        file: String,
        game: InstalledGame,
        patchId: String,
        title: String,
        onStep: (ProgramStep) -> Unit,
        confirmDone: suspend () -> Unit,
    ): ProgramResult? =
        translating {
            val runner = programs ?: throw PatchingException(PatchingProblem.PROGRAM)
            // Before the long backup.
            val inArchive = programIn(file, game, runner)
            runner.folderFor(game, inArchive ?: file)
            val changes =
                installer.installWith(
                    folderOf(game),
                    game.key,
                    patchId,
                    title,
                    archive = Paths.get(file).takeIf { inArchive != null },
                    onProgress = { done, total ->
                        onStep(ProgramStep.BackingUp(if (total == 0L) 1f else done.toFloat() / total))
                    },
                ) { unpacked ->
                    val program =
                        if (unpacked != null && inArchive != null) unpacked.resolve(inArchive) else Paths.get(file)
                    if (unpacked != null) keepOrigin(file, program)
                    onStep(ProgramStep.Running)
                    coroutineScope {
                        val running =
                            launch {
                                runner.run(program, game)
                                onStep(ProgramStep.Ended)
                            }
                        // The user may be first, because not every version of Proton notices the end.
                        confirmDone()
                        running.cancelAndJoin()
                    }
                    onStep(ProgramStep.Comparing)
                }
            changes?.let { ProgramResult(it.added, it.replaced, it.removed) }
        }

    override suspend fun undo(
        id: Int,
        leaveChanged: Boolean,
    ): UndoAnswer =
        translating {
            if (id < 0) return@translating withContext(Dispatchers.IO) { undoGuest(-id) }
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

                is PatchException.NeedsProgram -> {
                    val problem = if (e.programs.isEmpty()) PatchingProblem.NEEDS_TOOL else PatchingProblem.PROGRAM
                    problem to null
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

                is PatchException.UnsupportedName -> {
                    PatchingProblem.NAMES to e.path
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

    companion object {
        /** The folder in the downloads for the [GuestPatches]. */
        const val GUESTS = "VN Patches"

        /** Stands for the list of drives and other places. */
        private const val PLACES = ""

        /** RAR files cannot be installed yet, but choosing one tells why. */
        private val EXTENSIONS = setOf("zip", "7z", "rar", "exe")
    }
}
