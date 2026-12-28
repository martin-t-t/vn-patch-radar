package io.github.martintt.vnpatchradar.ui

import io.github.martintt.vnpatchradar.core.InstalledGame
import io.github.martintt.vnpatchradar.core.Patch
import io.github.martintt.vnpatchradar.core.download.DownloadSource
import io.github.martintt.vnpatchradar.core.download.DownloadableFile
import io.github.martintt.vnpatchradar.core.download.downloadSourceOf
import kotlinx.coroutines.flow.Flow

/** Installs patches on this device. Every function can throw a [PatchingException]. */
interface PatchingService {
    /**
     * Cleans up after an install or undo that was interrupted.
     *
     * @return the titles of patches for which that did not work.
     */
    suspend fun recover(): List<String>

    suspend fun installed(): List<InstalledPatchInfo>

    /** @param folder a path from an earlier listing, or null for the folder with downloads. */
    suspend fun browse(folder: String?): FolderListing

    /** Waits for files that may be patches and are downloaded from now on. Does not look into them. */
    fun newDownloads(): Flow<FileEntry>

    /** @return the files behind a link from [downloadSourceOf] that can be installed. */
    suspend fun findFiles(source: DownloadSource): List<DownloadableFile>

    /**
     * Saves the file in the folder with downloads. Nothing is left of it when this fails or is cancelled.
     *
     * @param onProgress gets the number of bytes so far, and of all when that is known.
     */
    suspend fun download(
        file: DownloadableFile,
        onProgress: (Long, Long?) -> Unit,
    ): FileEntry

    suspend fun suggest(
        file: String,
        gameFolder: String,
    ): PlaceSuggestion

    suspend fun preview(
        file: String,
        gameFolder: String,
        place: PatchPlace,
    ): PatchPreview

    /**
     * Leaves the game as it was when this fails or is cancelled.
     *
     * @param onProgress gets a value from 0 to 1.
     */
    suspend fun install(
        preview: PatchPreview,
        gameKey: String,
        patchId: String,
        title: String,
        onProgress: (Float) -> Unit,
    )

    /** To be asked when [suggest] says that the file is a program, or has one that installs the patch. */
    suspend fun inspectProgram(
        file: String,
        game: InstalledGame,
    ): ProgramInfo

    /**
     * Backs up the game, starts the program and waits until it is done. Cancelling does not end the program.
     *
     * @param onStep says what is going on.
     * @param confirmDone returns when the user says that the program is done. It may have started another one, and its
     * end is not always noticed. Is called when the program starts.
     * @return what changed in the folder of the game, or null when nothing did.
     */
    suspend fun runProgram(
        file: String,
        game: InstalledGame,
        patchId: String,
        title: String,
        onStep: (ProgramStep) -> Unit,
        confirmDone: suspend () -> Unit,
    ): ProgramResult?

    suspend fun undo(
        id: Int,
        leaveChanged: Boolean,
    ): UndoAnswer

    /** Whether [prepare] works on this device, for games that only GameNative can change. */
    val canPrepare: Boolean get() = false

    /**
     * Unpacks a patch where programs in GameNative can find it, with a script that installs it. Nothing is left of it
     * when this fails or is cancelled.
     *
     * @param onProgress gets a value from 0 to 1.
     */
    suspend fun prepare(
        file: String,
        game: InstalledGame,
        patchId: String,
        title: String,
        onProgress: (Float) -> Unit,
    ): PreparedPatch = throw PatchingException(PatchingProblem.GAME_MISSING)

    /** @return how it is now, or null when it is gone. */
    suspend fun prepared(id: Int): PreparedPatch? = null
}

/** What the scripts of a [PreparedPatch] did last. */
enum class PreparedStatus {
    WAITING,
    INSTALLED,

    /** Nothing in the game had the name of a file of the patch. */
    ONLY_ADDED,

    /** The program of the patch reported a problem, which does not have to mean much. */
    UNCERTAIN,
    NO_GAME,
    FAILED,
    UNDONE,
    UNDO_NO_GAME,
    UNDO_FAILED,
}

/**
 * A patch that the user installs or undoes by starting a script in GameNative.
 *
 * @property place the folders to open on drive D, one after the other.
 * @property program the one that the user has to go through, or null when there is none.
 * @property tool the program of the patch that the script uses by itself.
 */
data class PreparedPatch(
    val id: Int,
    val place: List<String>,
    val program: String? = null,
    val tool: String? = null,
    val status: PreparedStatus = PreparedStatus.WAITING,
)

/**
 * @property gameFolder the folder of the game as the program sees it.
 * @property backupSize how many bytes are copied before the program starts.
 * @property inArchive the name of the program, when the file is an archive with it.
 */
data class ProgramInfo(
    val gameFolder: String,
    val backupSize: Long,
    val inArchive: String? = null,
)

sealed interface ProgramStep {
    /** @property progress from 0 to 1. */
    data class BackingUp(
        val progress: Float = 0f,
    ) : ProgramStep

    data object Running : ProgramStep

    /** The program has ended. */
    data object Ended : ProgramStep

    data object Comparing : ProgramStep
}

/** How many files changed in the folder of the game. */
data class ProgramResult(
    val added: Int,
    val replaced: Int,
    val removed: Int,
)

/** @property halfUndone true when undoing it was started but did not finish. */
data class InstalledPatchInfo(
    val id: Int,
    val gameKey: String,
    val patchId: String,
    val title: String,
    val halfUndone: Boolean = false,
)

/**
 * @property parent the path to go up to, or null at the top.
 * @property entries folders, and files that may be patches.
 */
data class FolderListing(
    val name: String,
    val parent: String?,
    val entries: List<FileEntry>,
)

/** @property date in the form `2026-12-22`. */
data class FileEntry(
    val name: String,
    val path: String,
    val isFolder: Boolean,
    val size: Long = 0,
    val date: String? = null,
)

/** Which folder of the archive goes into which folder of the game. Empty for the main folder. */
data class PatchPlace(
    val archiveFolder: String = "",
    val gameFolder: String = "",
)

/** @property isCertain false when the user has to check it. */
data class PlaceSuggestion(
    val place: PatchPlace,
    val isCertain: Boolean,
    val archiveFolders: List<String>,
    val gameFolders: List<String>,
)

/**
 * What installing would change.
 *
 * @property skipped how many files of the archive are left out.
 * @property plan for the [PatchingService] itself.
 */
data class PatchPreview(
    val added: List<String>,
    val replaced: List<String>,
    val skipped: Int,
    val plan: Any? = null,
)

sealed interface UndoAnswer {
    data object Done : UndoAnswer

    /** Nothing was done, because these files are no longer those of the patch. */
    data class Changed(
        val files: List<String>,
    ) : UndoAnswer

    /** Nothing was done, because these patches have to be undone first. */
    data class Covered(
        val titles: List<String>,
    ) : UndoAnswer

    /** Only GameNative can undo it. */
    data class InGameNative(
        val patch: PreparedPatch,
    ) : UndoAnswer
}

class PatchingException(
    val problem: PatchingProblem,
    val detail: String? = null,
    cause: Throwable? = null,
) : Exception("$problem: $detail", cause)

enum class PatchingProblem {
    RAR,
    PROGRAM,

    /** It changes files of the game, but nothing that could do that was found. */
    NEEDS_TOOL,
    UNKNOWN_FILE,
    PASSWORD,
    COMPRESSION,
    DAMAGED,
    UNSAFE,

    /** The script for GameNative cannot have the name of a file in it. */
    NAMES,
    CONFLICT,
    NOTHING_TO_INSTALL,
    ALREADY_THERE,
    GAME_MISSING,
    NO_SPACE,
    OUTDATED,
    BACKUP_DAMAGED,
    BUSY,
    NOT_INSTALLED,

    /** Something went wrong, and so did putting the game back. */
    NOT_PUT_BACK,
    FOLDER_UNREADABLE,
    FILES,
    NOTHING_TO_DOWNLOAD,
    NOT_CONNECTED,
    SITE_BUSY,
    SITE_REFUSED,

    /** The program did not start, or the user said no to a warning of the system. */
    NOT_STARTED,
    NOT_FROM_STEAM,
    NO_PROTON,
}

internal fun messageFor(problem: PatchingException): String {
    val detail = problem.detail.orEmpty()
    return when (problem.problem) {
        PatchingProblem.RAR -> {
            "RAR files do not work yet. If you can, extract it and pack the files as a ZIP."
        }

        PatchingProblem.PROGRAM -> {
            "This patch is installed by a program. That only works on a PC or Steam Deck."
        }

        PatchingProblem.NEEDS_TOOL -> {
            "This patch needs a program to change the game, and this app found none for this device in it. The page " +
                "of the patch may say what to use. Nothing was installed."
        }

        PatchingProblem.UNKNOWN_FILE -> {
            "This is not a ZIP or 7Z file. If it should be one, download it again."
        }

        PatchingProblem.PASSWORD -> {
            "The archive needs a password. Extract it yourself and pack the files as a ZIP without one."
        }

        PatchingProblem.COMPRESSION -> {
            "The archive uses a compression that this app cannot read. Extract it yourself and pack the files as a ZIP."
        }

        PatchingProblem.DAMAGED -> {
            "The file is damaged or incomplete. Download it again."
        }

        PatchingProblem.UNSAFE -> {
            "The archive tries to write to a place it should not: $detail. It was not installed."
        }

        PatchingProblem.NAMES -> {
            "GameNative cannot install this patch, because of the name of a file in it: $detail."
        }

        PatchingProblem.CONFLICT -> {
            "The files do not fit in this folder, because of $detail. Choose another folder."
        }

        PatchingProblem.NOTHING_TO_INSTALL -> {
            "There are no files in this folder of the archive. Choose another folder."
        }

        PatchingProblem.ALREADY_THERE -> {
            "The game already has all files of this patch."
        }

        PatchingProblem.GAME_MISSING -> {
            "The folder of the game is not there. If it is on a drive or SD card, connect it."
        }

        PatchingProblem.NO_SPACE -> {
            "There is not enough free space. Free up $detail, then try again."
        }

        PatchingProblem.OUTDATED -> {
            "The game or the patch changed in the meantime. Go back and choose the file again."
        }

        PatchingProblem.BACKUP_DAMAGED -> {
            "The patch cannot be undone, because the backup of $detail is damaged. " +
                "Steam and GameNative can repair the game: look for “verify files” there."
        }

        PatchingProblem.BUSY -> {
            "Another window of this app is changing files. Wait until it is done."
        }

        PatchingProblem.NOT_INSTALLED -> {
            "This patch is not installed any more."
        }

        PatchingProblem.NOT_PUT_BACK -> {
            "Something went wrong, and the game could not be put back completely. " +
                "Close the game, then start this app again to finish that."
        }

        PatchingProblem.FOLDER_UNREADABLE -> {
            "This folder cannot be opened."
        }

        PatchingProblem.FILES -> {
            "A file could not be read or changed. Close the game, then try again."
        }

        PatchingProblem.NOTHING_TO_DOWNLOAD -> {
            "There is no file that this app can install. Look for the file on the page of the patch."
        }

        PatchingProblem.NOT_CONNECTED -> {
            "The download stopped. Check your connection, then try again."
        }

        PatchingProblem.SITE_BUSY -> {
            "The site does not allow more downloads right now. Try again in an hour, or open the page of the patch."
        }

        PatchingProblem.SITE_REFUSED -> {
            "The site did not give the file. It may be gone, or only work in a browser. Open the page of the patch."
        }

        PatchingProblem.NOT_STARTED -> {
            "The installer was not started."
        }

        PatchingProblem.NOT_FROM_STEAM -> {
            "On this device, installers can only be started for games from Steam."
        }

        PatchingProblem.NO_PROTON -> {
            "Installers run in the same place as the game, and that does not exist yet. Start the game once in Steam " +
                "with Proton, close it, then try again."
        }
    }
}

/**
 * The user opened the page of the [patch], so its file may be downloaded soon.
 *
 * @property file the last one that was downloaded since.
 * @property waiting whether this app still looks for files.
 */
data class ExpectedDownload(
    val game: LibraryGame,
    val patch: Patch,
    val file: FileEntry? = null,
    val waiting: Boolean = true,
)

/** What the user is doing with a patch of the [game]. */
data class Patching(
    val game: LibraryGame,
    val title: String,
    val step: PatchingStep,
    val patch: Patch? = null,
)

sealed interface PatchingStep {
    /** The source of the patch says something about malware. The user decides whether to go on. */
    data class Warning(
        val text: String,
    ) : PatchingStep

    /**
     * The user has to download the file in the browser.
     *
     * @property opened whether they went there, so that the file may come.
     */
    data class GettingFile(
        val link: String,
        val opened: Boolean = false,
    ) : PatchingStep

    /** @property listing null while the folder is read. */
    data class ChoosingFile(
        val listing: FolderListing? = null,
        val problem: PatchingException? = null,
    ) : PatchingStep

    /** @property files null while they are looked up. */
    data class ChoosingDownload(
        val link: String,
        val files: List<DownloadableFile>? = null,
        val problem: PatchingException? = null,
    ) : PatchingStep

    /** @property size null when the site does not tell it. */
    data class Downloading(
        val name: String,
        val received: Long = 0,
        val size: Long? = null,
    ) : PatchingStep

    data object Checking : PatchingStep

    /** @property preview null while it is made, or when there is a [problem]. */
    data class Previewing(
        val file: String,
        val suggestion: PlaceSuggestion,
        val place: PatchPlace = suggestion.place,
        val preview: PatchPreview? = null,
        val problem: PatchingException? = null,
    ) : PatchingStep {
        /** False when neither this app nor the user has decided about the place. */
        val isCertain get() = suggestion.isCertain || place != suggestion.place
    }

    /** @property inArchive whether a folder of the archive is chosen, or else one of the game. */
    data class ChoosingPlace(
        val from: Previewing,
        val inArchive: Boolean,
    ) : PatchingStep

    /**
     * Tells how to install a patch with GameNative, for games that only GameNative can change.
     *
     * @property file the name of the file in the downloads, or null when the user has to get it.
     */
    data class UsingGameNative(
        val file: String? = null,
    ) : PatchingStep

    /** The patch is unpacked for GameNative. */
    data class Preparing(
        val progress: Float = 0f,
    ) : PatchingStep

    /** Tells how to start the script in GameNative, and waits for its result. */
    data class InGameNative(
        val patch: PreparedPatch,
        val undo: Boolean = false,
    ) : PatchingStep

    data class Installing(
        val progress: Float = 0f,
        val cancelling: Boolean = false,
    ) : PatchingStep

    /** Asks before a program is started. */
    data class AskingProgram(
        val file: FileEntry,
        val info: ProgramInfo,
        val problem: PatchingException? = null,
    ) : PatchingStep

    data class RunningProgram(
        val gameFolder: String,
        val now: ProgramStep = ProgramStep.BackingUp(),
    ) : PatchingStep

    /** @property answer why it could not be done at once. */
    data class AskingUndo(
        val patch: InstalledPatchInfo,
        val answer: UndoAnswer? = null,
        val problem: PatchingException? = null,
    ) : PatchingStep

    data object Undoing : PatchingStep

    /** @property canPlay whether it makes sense to start the game now. */
    data class Finished(
        val message: String,
        val title: String = "Done",
        val canPlay: Boolean = false,
    ) : PatchingStep
}

/** The first link of the patch that this app can download from. */
internal val Patch.downloadLink get() = links.firstOrNull { downloadSourceOf(it.url) != null }?.url

/** The page of the patch, or null when it is not in the list. */
internal val Patching.link get() = patch?.links?.firstOrNull()?.url

/** Whether the user only has to wait. */
internal val PatchingStep.showsProgress
    get() =
        this is PatchingStep.Downloading || this is PatchingStep.Preparing || this is PatchingStep.Installing ||
            this == PatchingStep.Undoing

/** From 0 to 1, for the steps that take a while and know how far they are. */
internal val PatchingStep.progress: Float?
    get() =
        when (this) {
            is PatchingStep.Downloading -> size?.takeIf { it > 0 }?.let { received.toFloat() / it }
            is PatchingStep.Preparing -> progress
            is PatchingStep.Installing -> progress
            is PatchingStep.RunningProgram -> (now as? ProgramStep.BackingUp)?.progress
            else -> null
        }

/** While this is so, the user cannot leave. */
internal val PatchingStep.isBusy get() =
    this is PatchingStep.Installing || this is PatchingStep.RunningProgram || this == PatchingStep.Undoing
