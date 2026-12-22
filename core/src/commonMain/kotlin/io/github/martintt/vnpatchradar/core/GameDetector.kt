package io.github.martintt.vnpatchradar.core

/** Finds the games installed on the current device. Implementations never modify launcher files. */
fun interface GameDetector {
    /** Looks again on every call. */
    suspend fun detectInstalledGames(): DetectionResult
}

/** @property problems what went wrong; the [games] that could be read are still listed. */
data class DetectionResult(
    val games: List<InstalledGame>,
    val problems: List<DetectionProblem> = emptyList(),
)

sealed interface DetectionProblem {
    /** The launcher is not installed, or not where it is expected. */
    data object LauncherNotFound : DetectionProblem

    /** The launcher lists a folder that is not there, for example on an SD card that was taken out. */
    data class LibraryNotFound(
        val path: String,
    ) : DetectionProblem

    /** The user has to share a folder with this app first. */
    data object FolderNotChosen : DetectionProblem

    /** The shared folder was deleted, or the permission to read it was taken back. */
    data object FolderAccessLost : DetectionProblem

    /** The shared folder has no list of games. */
    data object FolderEmpty : DetectionProblem

    /** The file or folder is damaged or may not be read. */
    data class Unreadable(
        val path: String,
    ) : DetectionProblem
}
