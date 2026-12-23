package io.github.martintt.vnpatchradar.desktop

import io.github.martintt.vnpatchradar.patching.Installation
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.attribute.PosixFilePermission
import kotlin.io.path.absolutePathString
import kotlin.io.path.createDirectories
import kotlin.io.path.getPosixFilePermissions
import kotlin.io.path.setPosixFilePermissions

/** Returns null when the app was not installed from one of its packages, such as during development. */
internal fun installation(
    data: Path,
    isWindows: Boolean = IS_WINDOWS,
    property: (String) -> String? = System::getProperty,
    environment: (String) -> String? = System::getenv,
): Installation? =
    if (isWindows) {
        property("jpackage.app-path")?.let { WindowsInstallation(Path.of(it), data.resolve("updates")) }
    } else {
        environment("APPIMAGE")?.ifBlank { null }?.let { AppImage(Path.of(it)) }
    }

/** Replaces the file. The app that runs keeps using the old one until it closes. */
internal class AppImage(
    private val file: Path,
) : Installation {
    override val suffix = "-x86_64.AppImage"
    override val download: Path = file.resolveSibling(".vn-patch-radar-update.part")

    override fun prepare() {
        download.setPosixFilePermissions(file.getPosixFilePermissions() + PosixFilePermission.OWNER_EXECUTE)
        Files.move(download, file, ATOMIC_MOVE, REPLACE_EXISTING)
    }

    override suspend fun restartWhenClosed() =
        startHelper(
            listOf(
                "/bin/sh",
                "-c",
                "while kill -0 \"\$1\" 2>/dev/null; do sleep 0.2; done; exec \"\$2\"",
                "sh",
                "${ProcessHandle.current().pid()}",
                file.absolutePathString(),
            ),
        )
}

/** Runs the new installer over the installed version, in the same folder. */
internal class WindowsInstallation(
    private val program: Path,
    private val folder: Path,
) : Installation {
    override val suffix = "-windows.msi"
    override val download: Path = folder.resolve("update.msi")

    override fun prepare() = Unit

    override suspend fun restartWhenClosed() {
        val script = checkNotNull(javaClass.getResource("/update.ps1")).readText()
        val system = System.getenv("SystemRoot") ?: "C:\\Windows"
        startHelper(
            listOf(
                "$system\\System32\\WindowsPowerShell\\v1.0\\powershell.exe",
                "-NoProfile",
                "-NonInteractive",
                "-WindowStyle",
                "Hidden",
                "-Command",
                script,
            ),
            // These are not part of the script, so that no name can change what it does.
            mapOf(
                "VN_UPDATE_PROGRAM" to program.absolutePathString(),
                "VN_UPDATE_FOLDER" to program.toAbsolutePath().parent.toString(),
                "VN_UPDATE_FILE" to download.absolutePathString(),
            ),
        )
    }
}

private fun startHelper(
    command: List<String>,
    environment: Map<String, String> = emptyMap(),
) {
    val builder = ProcessBuilder(command)
    // The start program of the app leaves notes to itself here. They must not reach the new version.
    builder.environment().keys.removeAll { it.startsWith("_JPACKAGE") }
    builder.environment() += environment
    builder
        .redirectOutput(ProcessBuilder.Redirect.DISCARD)
        .redirectError(ProcessBuilder.Redirect.DISCARD)
        .start()
}

/** Updates to a [file] that is already on this computer, and starts that version. */
internal fun installUpdate(
    file: Path,
    installation: Installation,
) {
    installation.download.parent.createDirectories()
    Files.copy(file, installation.download, REPLACE_EXISTING)
    installation.prepare()
    runBlocking { installation.restartWhenClosed() }
}
