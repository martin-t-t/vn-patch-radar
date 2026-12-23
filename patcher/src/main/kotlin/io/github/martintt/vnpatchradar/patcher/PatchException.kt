package io.github.martintt.vnpatchradar.patcher

/** Why a patch cannot be installed or undone. The game is as it was, unless stated otherwise. */
sealed class PatchException(
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause) {
    /** @property format what the file is, or null when that is not known. */
    class UnsupportedFile(
        val format: ArchiveFormat?,
    ) : PatchException("Not a file that can be installed: $format")

    /** @property programs those in the archive that may do it, the best one first. Copying the files does nothing. */
    class NeedsProgram(
        val programs: List<String>,
    ) : PatchException("The patch has to be installed by a program")

    class PasswordProtected : PatchException("The archive needs a password")

    /** The archive uses a rare compression method. */
    class UnsupportedCompression(
        cause: Throwable? = null,
    ) : PatchException("The compression of the archive is not supported", cause)

    class DamagedArchive(
        cause: Throwable? = null,
    ) : PatchException("The archive is damaged or incomplete", cause)

    /** The archive tries to write where it should not. */
    class UnsafePath(
        val path: String,
    ) : PatchException("Unsafe path in the archive: $path")

    /** A file would have to replace a folder, or the other way round, or two files have the same place. */
    class Conflict(
        val path: String,
    ) : PatchException("Cannot be placed: $path")

    /** The scripts for GameNative cannot have this name in them. */
    class UnsupportedName(
        val path: String,
    ) : PatchException("Cannot be used in a script: $path")

    class NothingToInstall : PatchException("The archive has no files for this folder")

    class AlreadyThere : PatchException("The game has all files of the patch already")

    class GameFolderMissing : PatchException("The folder of the game is not there")

    class NotEnoughSpace(
        val missingBytes: Long,
    ) : PatchException("$missingBytes more bytes are needed")

    /** The game or the archive changed after the preview. */
    class PlanOutdated : PatchException("The files changed since the preview")

    /** The patch cannot be undone, because its backup is not intact. */
    class BackupDamaged(
        val path: String,
    ) : PatchException("The backup of $path is missing or damaged")

    /** Another window of the app is changing files. */
    class Busy : PatchException("Another install is running")

    class NotInstalled : PatchException("This patch is not installed")
}
