package io.github.martintt.vnpatchradar.patching

import io.github.martintt.vnpatchradar.core.download.DownloadClient
import io.github.martintt.vnpatchradar.core.download.DownloadableFile
import io.github.martintt.vnpatchradar.ui.AppUpdater
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.nio.file.Path
import java.security.MessageDigest
import kotlin.io.path.createDirectories
import kotlin.io.path.deleteIfExists
import kotlin.io.path.outputStream

private const val OWNER = "martin-t-t"
private const val PROJECT = "vn-patch-radar"
private const val PROJECT_PAGE = "https://github.com/$OWNER/$PROJECT/releases"

/** How this copy of the app is installed, which decides how a new version takes its place. */
interface Installation {
    /** How the name of the file for this kind of installation ends. */
    val suffix: String

    /** Where to download the new version to. */
    val download: Path

    /** Puts a complete [download] in its place, as far as that is possible while the app runs. */
    fun prepare()

    /**
     * Starts what waits until the app has closed, then finishes the update and starts the app again. Where the system
     * closes the app for that, this only returns or throws when it did not.
     */
    suspend fun restartWhenClosed()
}

/**
 * Gets new versions from the releases of the project on GitHub.
 *
 * @param close closes the app.
 */
class ReleaseUpdater(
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

    override suspend fun restart() {
        installation.restartWhenClosed()
        close()
    }
}

/** Compares versions such as `1.10.0`. Anything else is never newer. */
fun isNewer(
    version: String,
    than: String,
): Boolean {
    val new = parseVersion(version) ?: return false
    val old = parseVersion(than) ?: return false
    return new.zip(old).firstOrNull { (a, b) -> a != b }?.let { (a, b) -> a > b } ?: false
}

private fun parseVersion(version: String) = version.split('.').mapNotNull { it.toIntOrNull() }.takeIf { it.size == 3 }
