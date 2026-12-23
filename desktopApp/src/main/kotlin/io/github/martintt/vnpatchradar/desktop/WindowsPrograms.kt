package io.github.martintt.vnpatchradar.desktop

import com.sun.jna.platform.win32.Kernel32
import com.sun.jna.platform.win32.Shell32
import com.sun.jna.platform.win32.ShellAPI.SHELLEXECUTEINFO
import com.sun.jna.platform.win32.WinError
import com.sun.jna.platform.win32.WinUser
import io.github.martintt.vnpatchradar.core.InstalledGame
import io.github.martintt.vnpatchradar.patching.ProgramRunner
import io.github.martintt.vnpatchradar.ui.PatchingException
import io.github.martintt.vnpatchradar.ui.PatchingProblem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.nio.file.Path
import kotlin.time.Duration.Companion.milliseconds

private const val SEE_MASK_NOCLOSEPROCESS = 0x40
private const val SEE_MASK_NOASYNC = 0x100

/** This app explains errors itself. Warnings about the program are still shown. */
private const val SEE_MASK_FLAG_NO_UI = 0x400

/** Starts programs like the Explorer does, so that Windows shows its warnings and asks for administrator rights. */
internal object WindowsPrograms : ProgramRunner {
    override fun folderFor(
        game: InstalledGame,
        program: String,
    ) = game.folder ?: throw PatchingException(PatchingProblem.GAME_MISSING)

    override suspend fun run(
        program: Path,
        game: InstalledGame,
    ) = withContext(Dispatchers.IO) {
        val request =
            SHELLEXECUTEINFO().apply {
                fMask = SEE_MASK_NOCLOSEPROCESS or SEE_MASK_NOASYNC or SEE_MASK_FLAG_NO_UI
                lpVerb = "open"
                lpFile = "${program.toAbsolutePath()}"
                lpDirectory = "${program.toAbsolutePath().parent}"
                nShow = WinUser.SW_SHOWNORMAL
            }
        if (!Shell32.INSTANCE.ShellExecuteEx(request)) {
            // Also when the user answered a warning with no.
            throw PatchingException(PatchingProblem.NOT_STARTED, "Windows error ${Kernel32.INSTANCE.GetLastError()}")
        }
        val process = request.hProcess ?: return@withContext
        try {
            while (Kernel32.INSTANCE.WaitForSingleObject(process, 0) == WinError.WAIT_TIMEOUT) delay(300.milliseconds)
        } finally {
            Kernel32.INSTANCE.CloseHandle(process)
        }
        Unit
    }
}
