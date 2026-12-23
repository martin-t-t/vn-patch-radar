package io.github.martintt.vnpatchradar.patcher

import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.exists
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name
import kotlin.io.path.readText

@Serializable
internal enum class InstallState {
    /** The game has not been changed yet. */
    PREPARING,

    /** Some files may have been changed. */
    APPLYING,

    /** The whole game is backed up, and a program may be changing it. */
    RUNNING,
    INSTALLED,

    /** Some files may have been put back. */
    UNDOING,
}

/**
 * @property path in the folder of the game, with `/`.
 * @property newHash of the file from the patch, or null when an installer removed the file.
 * @property oldHash of the file it replaced, or null when there was none.
 * @property backup the name of the copy of the replaced file.
 */
@Serializable
internal data class ChangedFile(
    val path: String,
    val newHash: String?,
    val oldHash: String? = null,
    val backup: String,
)

/** A file of the game before an installer was started. */
@Serializable
internal data class OriginalFile(
    val path: String,
    val hash: String,
    val backup: String,
)

/**
 * @property sameFiles paths of files in the patch that the game had already.
 * @property newFolders folders that the patch adds, parents first.
 * @property originals and [originalFolders] are the whole game, only while an installer runs.
 */
@Serializable
internal data class InstallRecord(
    val number: Int,
    val gameKey: String,
    val game: String,
    val patchId: String,
    val title: String,
    val state: InstallState,
    val files: List<ChangedFile> = emptyList(),
    val sameFiles: List<String> = emptyList(),
    val newFolders: List<String> = emptyList(),
    val originals: List<OriginalFile> = emptyList(),
    val originalFolders: List<String> = emptyList(),
)

/** Keeps a numbered folder for each install, with its record and the backup of the replaced files. */
internal class InstallRecords(
    private val root: Path,
) {
    fun load(): List<InstallRecord> =
        numbers().mapNotNull { number ->
            val file = folder(number).resolve(RECORD)
            try {
                if (file.exists()) json.decodeFromString<InstallRecord>(file.readText()) else null
            } catch (_: SerializationException) {
                // The folder stays, because it may have the only copy of a file.
                null
            }
        }

    /** Saves all at once, so that a crash leaves either the old or the new record. */
    fun save(record: InstallRecord) {
        val folder = Files.createDirectories(folder(record.number))
        val next = folder.resolve("$RECORD.new")
        writeSafely(next) { it.write(json.encodeToString(record).encodeToByteArray()) }
        moveInPlace(next, folder.resolve(RECORD))
    }

    /** Folders whose record was never written, or is deleted already. Nothing in them is needed. */
    fun leftovers(): List<Path> = numbers().map(::folder).filterNot { it.resolve(RECORD).exists() }

    fun delete(record: InstallRecord) {
        val folder = folder(record.number)
        // First, so that a crash does not leave a record without its backup.
        Files.deleteIfExists(folder.resolve(RECORD))
        folder.toFile().deleteRecursively()
    }

    fun nextNumber() = (numbers().lastOrNull() ?: 0) + 1

    fun backup(
        record: InstallRecord,
        name: String,
    ): Path = folder(record.number).resolve(name)

    private fun folder(number: Int) = root.resolve("$number")

    private fun numbers(): List<Int> =
        if (root.exists()) root.listDirectoryEntries().mapNotNull { it.name.toIntOrNull() }.sorted() else emptyList()

    private companion object {
        const val RECORD = "install.json"
        val json = Json { ignoreUnknownKeys = true }
    }
}
