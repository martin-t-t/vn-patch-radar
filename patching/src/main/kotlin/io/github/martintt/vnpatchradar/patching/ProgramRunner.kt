package io.github.martintt.vnpatchradar.patching

import io.github.martintt.vnpatchradar.core.InstalledGame
import java.nio.file.Path

/** Starts Windows programs, such as the installer of a patch. */
interface ProgramRunner {
    /**
     * Finds out whether programs can run for the [game].
     *
     * @return the folder of the game as the program sees it.
     * @throws io.github.martintt.vnpatchradar.ui.PatchingException when they cannot.
     */
    fun folderFor(game: InstalledGame): String

    /** Returns when the [program] has ended. Cancelling does not end it. */
    suspend fun run(
        program: Path,
        game: InstalledGame,
    )
}
