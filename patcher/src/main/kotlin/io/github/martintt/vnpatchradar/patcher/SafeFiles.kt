package io.github.martintt.vnpatchradar.patcher

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

/** Only returns once the content is really on the disk, so that it survives a power loss. */
internal inline fun writeSafely(
    file: Path,
    write: (OutputStream) -> Unit,
) = FileOutputStream(file.toFile()).use {
    write(it)
    it.flush()
    it.fd.sync()
}

/** Replaces [to] in one step, so that it is never half written. Both must be on the same disk. */
internal fun moveInPlace(
    from: Path,
    to: Path,
) {
    Files.move(from, to, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
}

/** Reads until the end, and stops early when the coroutine is cancelled. */
internal suspend fun InputStream.forEachBlock(onBlock: (ByteArray, Int) -> Unit) {
    val buffer = ByteArray(1 shl 17)
    while (true) {
        currentCoroutineContext().ensureActive()
        val count = read(buffer)
        if (count < 0) return
        onBlock(buffer, count)
    }
}

internal class Sha256 {
    private val digest = MessageDigest.getInstance("SHA-256")

    fun add(
        bytes: ByteArray,
        count: Int,
    ) = digest.update(bytes, 0, count)

    fun result() = digest.digest().joinToString("") { "%02x".format(it) }
}

/** Copies the file and returns the hash of what was read. */
internal suspend fun copySafely(
    from: Path,
    to: Path,
): String {
    val hash = Sha256()
    Files.newInputStream(from).use { input ->
        writeSafely(to) { output ->
            input.forEachBlock { bytes, count ->
                hash.add(bytes, count)
                output.write(bytes, 0, count)
            }
        }
    }
    return hash.result()
}

/** Like [copySafely], but the copy may be lost when the power fails. Much faster for many files. */
internal suspend fun copyQuickly(
    from: Path,
    to: Path,
    onBlock: (Int) -> Unit,
): String {
    val hash = Sha256()
    Files.newInputStream(from).use { input ->
        Files.newOutputStream(to).use { output ->
            input.forEachBlock { bytes, count ->
                hash.add(bytes, count)
                output.write(bytes, 0, count)
                onBlock(count)
            }
        }
    }
    return hash.result()
}

/** Null when there is no such file. */
internal suspend fun hashOf(file: Path): String? {
    if (!Files.isRegularFile(file)) return null
    val hash = Sha256()
    Files.newInputStream(file).use { input -> input.forEachBlock(hash::add) }
    return hash.result()
}

/** Kept free, so that the device still works afterwards. */
private const val SPARE = 50_000_000L

internal fun requireSpace(
    folder: Path,
    size: Long,
) {
    // Android refuses Files.getFileStore to every app.
    val missing = size + SPARE - folder.toFile().usableSpace
    if (missing > 0) throw PatchException.NotEnoughSpace(missing)
}
