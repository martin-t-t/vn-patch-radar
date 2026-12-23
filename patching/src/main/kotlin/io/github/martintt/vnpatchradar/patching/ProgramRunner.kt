package io.github.martintt.vnpatchradar.patching

import io.github.martintt.vnpatchradar.core.InstalledGame
import java.nio.file.Path

/** Starts Windows programs, such as the installer of a patch. */
interface ProgramRunner {
    /** Picks the one that fits this device from the [programs] of a patch, or null when there is none. */
    fun choose(programs: List<String>): String? = programs.find { it.endsWith(".exe", ignoreCase = true) }

    /**
     * Finds out whether the [program] can run for the [game].
     *
     * @return the folder of the game as the program sees it.
     * @throws io.github.martintt.vnpatchradar.ui.PatchingException when they cannot.
     */
    fun folderFor(
        game: InstalledGame,
        program: String,
    ): String

    /** Returns when the [program] has ended. Cancelling does not end it. */
    suspend fun run(
        program: Path,
        game: InstalledGame,
    )
}
