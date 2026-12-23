package io.github.martintt.vnpatchradar.desktop

import io.github.martintt.vnpatchradar.core.download.DownloadClient
import io.github.martintt.vnpatchradar.core.download.DownloadableFile
import io.github.martintt.vnpatchradar.ui.AppUpdater
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.attribute.PosixFilePermission
import java.security.MessageDigest
import kotlin.io.path.absolutePathString
import kotlin.io.path.createDirectories
import kotlin.io.path.deleteIfExists
import kotlin.io.path.getPosixFilePermissions
import kotlin.io.path.outputStream
import kotlin.io.path.setPosixFilePermissions

private const val OWNER = "martin-t-t"
private const val PROJECT = "vn-patch-radar"
private const val PROJECT_PAGE = "https://github.com/$OWNER/$PROJECT/releases"

/** How this copy of the app is installed, which decides how a new version takes its place. */
internal interface Installation {
    /** How the name of the file for this kind of installation ends. */
    val suffix: String

    /** Where to download the new version to. */
    val download: Path

    /** Puts a complete [download] in its place, as far as that is possible while the app runs. */
    fun prepare()

    /** Starts what waits until the app has closed, then finishes the update and starts the app again. */
    fun restartWhenClosed()
}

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

    override fun restartWhenClosed() =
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

    override fun restartWhenClosed() {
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

/**
 * Gets new versions from the releases of the project on GitHub.
 *
 * @param close closes the app.
 */
internal class ReleaseUpdater(
    override val version: String,
    private val installation: Installation,
    private val client: DownloadClient,
    private val close: () -> Unit,
) : AppUpdater {
    override val page = "$PROJECT_PAGE/latest"

    private var found: DownloadableFile? = null

    override suspend fun findNewer(): String? {
        // The last update is done with it.
        withContext(Dispatchers.IO) { installation.download.deleteIfExists() }
        val release = client.findLatestRelease(OWNER, PROJECT) ?: return null
        val newer = release.tag.removePrefix("v")
        // Without a hash there is no way to know that the file is right.
        found =
            release.files.find {
                it.name.endsWith(installation.suffix) && it.sha256 != null &&
                    it.url.startsWith("$PROJECT_PAGE/download/")
            }
        return newer.takeIf { found != null && isNewer(it, version) }
    }

    override suspend fun download(onProgress: (Float) -> Unit) =
        withContext(Dispatchers.IO) {
            val file = checkNotNull(found)
            val target = installation.download
            target.parent.createDirectories()
            try {
                val hash = MessageDigest.getInstance("SHA-256")
                var size: Long? = file.size
                var received = 0L
                target.outputStream().use { output ->
                    client.download(file, onStart = { size = it ?: size }) { bytes, count ->
                        output.write(bytes, 0, count)
                        hash.update(bytes, 0, count)
                        received += count
                        size?.let { onProgress(received.toFloat() / it) }
                    }
                }
                val sha256 = hash.digest().joinToString("") { "%02x".format(it) }
                if (sha256 != file.sha256) throw IOException("The file is not the one of the release")
                installation.prepare()
            } catch (e: Throwable) {
                target.deleteIfExists()
                throw e
            }
        }

    override fun restart() {
        installation.restartWhenClosed()
        close()
    }
}

/** Compares versions such as `1.10.0`. Anything else is never newer. */
internal fun isNewer(
    version: String,
    than: String,
): Boolean {
    val new = parseVersion(version) ?: return false
    val old = parseVersion(than) ?: return false
    return new.zip(old).firstOrNull { (a, b) -> a != b }?.let { (a, b) -> a > b } ?: false
}

private fun parseVersion(version: String) = version.split('.').mapNotNull { it.toIntOrNull() }.takeIf { it.size == 3 }

/** Updates to a [file] that is already on this computer, and starts that version. */
internal fun installUpdate(
    file: Path,
    installation: Installation,
) {
    installation.download.parent.createDirectories()
    Files.copy(file, installation.download, REPLACE_EXISTING)
    installation.prepare()
    installation.restartWhenClosed()
}
