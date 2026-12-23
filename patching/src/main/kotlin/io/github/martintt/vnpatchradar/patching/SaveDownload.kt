package io.github.martintt.vnpatchradar.patching

import io.github.martintt.vnpatchradar.core.download.DownloadClient
import io.github.martintt.vnpatchradar.core.download.DownloadableFile
import io.github.martintt.vnpatchradar.patcher.PatchException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import kotlin.io.path.deleteIfExists
import kotlin.io.path.exists
import kotlin.io.path.outputStream

/** Downloads into a file next to the final one, so that a half file never looks like a whole one. */
internal suspend fun saveDownload(
    client: DownloadClient,
    file: DownloadableFile,
    folder: Path,
    onProgress: (Long, Long?) -> Unit,
): File =
    withContext(Dispatchers.IO) {
        val name = safeFileName(file.name)
        val part = Files.createTempFile(folder, "vn-patch-radar-", ".part")
        try {
            val hash = MessageDigest.getInstance("SHA-256")
            var received = 0L
            var size = file.size
            part.outputStream().use { output ->
                client.download(
                    file,
                    onStart = {
                        size = it
                        val missing = (it ?: 0) - folder.toFile().usableSpace
                        if (missing > 0) throw PatchException.NotEnoughSpace(missing)
                    },
                ) { bytes, count ->
                    output.write(bytes, 0, count)
                    hash.update(bytes, 0, count)
                    received += count
                    onProgress(received, size)
                }
            }
            val sha256 = hash.digest().joinToString("") { "%02x".format(it) }
            if (file.sha256 != null && file.sha256 != sha256) throw PatchException.DamagedArchive()
            val saved = Files.move(part, freeName(folder, name)).toFile()
            if (saved.extension == "exe" && IS_WINDOWS) markAsDownloaded(saved)
            saved
        } finally {
            part.deleteIfExists()
        }
    }

private val IS_WINDOWS = System.getProperty("os.name").startsWith("Windows")

/** Browsers do this too. Windows then checks the program before it starts, and warns when it does not know it. */
private fun markAsDownloaded(file: File) {
    try {
        FileOutputStream("$file:Zone.Identifier").use { it.write("[ZoneTransfer]\r\nZoneId=3\r\n".encodeToByteArray()) }
    } catch (_: IOException) {
        // Not all disks can store it.
    }
}

/** Like browsers do: `patch (1).zip` when there is a `patch.zip`. */
private fun freeName(
    folder: Path,
    name: String,
): Path {
    val base = name.substringBeforeLast('.')
    val extension = name.substringAfterLast('.')
    return generateSequence(0) { it + 1 }
        .map { folder.resolve(if (it == 0) name else "$base ($it).$extension") }
        .first { !it.exists() }
}

/** The name comes from the internet, so it must not lead to another folder or have a special meaning. */
internal fun safeFileName(name: String): String {
    val extension = name.substringAfterLast('.').lowercase().takeIf { it in setOf("7z", "exe") } ?: "zip"
    val base =
        name
            .substringBeforeLast('.')
            .replace(Regex("""[<>:"/\\|?*\p{Cc}\p{Cf}]"""), "_")
            .trim('.', ' ')
            .take(100)
            .trimEnd('.', ' ')
    val isReserved = Regex("""(con|prn|aux|nul|com\d|lpt\d)(\..*)?""", RegexOption.IGNORE_CASE).matches(base)
    return "${if (base.isEmpty() || isReserved) "patch $base".trim() else base}.$extension"
}
