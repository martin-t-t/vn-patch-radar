package io.github.martintt.vnpatchradar.patcher

import org.apache.commons.compress.MemoryLimitException
import org.apache.commons.compress.PasswordRequiredException
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry
import org.apache.commons.compress.archivers.zip.ZipFile
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.nio.file.Files
import java.nio.file.Path

enum class ArchiveFormat {
    ZIP,
    SEVEN_ZIP,
    RAR,

    /** A Windows program, which may be an installer. */
    EXE,
    ;

    companion object {
        private val SIGNATURES =
            listOf(
                ZIP to byteArrayOf('P'.code.toByte(), 'K'.code.toByte(), 3, 4),
                SEVEN_ZIP to
                    byteArrayOf(
                        '7'.code.toByte(),
                        'z'.code.toByte(),
                        0xBC.toByte(),
                        0xAF.toByte(),
                        0x27,
                        0x1C,
                    ),
                RAR to "Rar!".encodeToByteArray(),
                EXE to "MZ".encodeToByteArray(),
            )

        /** Looks at the content, because the name of a download can say anything. */
        fun of(file: Path): ArchiveFormat? {
            val start = ByteArray(6)
            Files.newInputStream(file).use { it.readUpTo(start) }
            return SIGNATURES.find { (_, signature) -> start.take(signature.size) == signature.toList() }?.first
        }
    }
}

private fun InputStream.readUpTo(bytes: ByteArray) {
    var count = 0
    while (count < bytes.size) {
        val read = read(bytes, count, bytes.size - count)
        if (read < 0) return
        count += read
    }
}

/** @property name the path in the archive, not checked in any way. */
internal class ArchiveFile(
    val name: String,
    val size: Long,
    val crc: Long?,
)

/** The files in an archive. Folders are left out, because the files say which ones are needed. */
internal interface PatchArchive : Closeable {
    val files: List<ArchiveFile>

    /** Reads all files, in the order that is fastest for the archive. */
    suspend fun read(onFile: suspend (ArchiveFile, InputStream) -> Unit)

    companion object {
        fun open(file: Path): PatchArchive = DreamTrad.recognise(openAsItIs(file))

        /** Does not look for archives inside the archive. */
        fun openAsItIs(file: Path): PatchArchive =
            when (val format = ArchiveFormat.of(file)) {
                ArchiveFormat.ZIP -> translatingErrors { ZipPatchArchive(file) }
                ArchiveFormat.SEVEN_ZIP -> translatingErrors { SevenZipPatchArchive(file) }
                else -> throw PatchException.UnsupportedFile(format)
            }
    }
}

/** The library reports all kinds of damage in all kinds of ways. */
internal inline fun <T> translatingErrors(read: () -> T): T =
    try {
        read()
    } catch (e: PasswordRequiredException) {
        throw PatchException.PasswordProtected()
    } catch (e: MemoryLimitException) {
        throw PatchException.UnsupportedCompression(e)
    } catch (e: NoClassDefFoundError) {
        // Rare methods, such as Zstandard, need libraries that the app does not have.
        throw PatchException.UnsupportedCompression(e)
    } catch (e: UnsupportedOperationException) {
        throw PatchException.UnsupportedCompression(e)
    } catch (e: IOException) {
        if (e.message.orEmpty().contains("unsupported", ignoreCase = true)) {
            throw PatchException.UnsupportedCompression(e)
        }
        throw PatchException.DamagedArchive(e)
    } catch (e: IllegalArgumentException) {
        throw PatchException.DamagedArchive(e)
    } catch (e: IndexOutOfBoundsException) {
        throw PatchException.DamagedArchive(e)
    }

/** Tells damage of the archive from problems with the disk that the files are written to. */
internal class ArchiveInput(
    private val input: InputStream,
) : InputStream() {
    override fun read() = translatingErrors { input.read() }

    override fun read(
        bytes: ByteArray,
        offset: Int,
        length: Int,
    ) = translatingErrors { input.read(bytes, offset, length) }
}

private class ZipPatchArchive(
    file: Path,
) : PatchArchive {
    private val zip = ZipFile.builder().setPath(file).get()

    private val entries: Map<ArchiveFile, ZipArchiveEntry>

    init {
        try {
            val all = zip.entries.toList()
            // When the list of files is damaged, the library leaves out the rest without a word.
            if (all.size and 0xFFFF != promisedEntries(file)) throw PatchException.DamagedArchive()
            entries =
                all
                    .map { it to nameOf(it) }
                    .filterNot { (entry, name) -> entry.isDirectory || name.endsWith('/') || name.endsWith('\\') }
                    .onEach { (entry, name) -> check(entry, name) }
                    .associate { (entry, name) -> ArchiveFile(name, entry.size, entry.crc) to entry }
        } catch (e: Exception) {
            zip.close()
            throw e
        }
    }

    override val files = entries.keys.toList()

    private fun check(
        entry: ZipArchiveEntry,
        name: String,
    ) {
        if (entry.generalPurposeBit.usesEncryption()) throw PatchException.PasswordProtected()
        if (entry.isUnixSymlink) throw PatchException.UnsafePath(name)
        if (!zip.canReadEntryData(entry)) throw PatchException.UnsupportedCompression()
    }

    override suspend fun read(onFile: suspend (ArchiveFile, InputStream) -> Unit) =
        entries.forEach { (file, entry) ->
            translatingErrors { zip.getInputStream(entry) }.use { onFile(file, it) }
        }

    override fun close() = zip.close()

    private companion object {
        /** Older ZIP files do not say how names are written. Those made on a Japanese Windows use Shift JIS. */
        val CHARSETS = listOf("UTF-8", "windows-31j", "IBM437").filter(Charset::isSupported).map(Charset::forName)

        const val END_SIGNATURE = 0x06054B50
        const val END_SIZE = 22

        /** Reads the number of entries, of which only the lowest 16 bits are certain, from the end of the file. */
        fun promisedEntries(file: Path): Int? =
            FileChannel.open(file).use { channel ->
                val size = minOf(channel.size(), END_SIZE + 0xFFFFL).toInt()
                val end = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)
                channel.position(channel.size() - size)
                while (end.hasRemaining()) {
                    if (channel.read(end) < 0) return null
                }
                val start =
                    (size - END_SIZE downTo 0).find {
                        val commentSize = end.getShort(it + END_SIZE - 2).toInt() and 0xFFFF
                        end.getInt(it) == END_SIGNATURE && it + END_SIZE + commentSize == size
                    }
                start?.let { end.getShort(it + 10).toInt() and 0xFFFF }
            }

        fun nameOf(entry: ZipArchiveEntry): String {
            val raw = entry.rawName
            val isKnown =
                entry.generalPurposeBit.usesUTF8ForNames() ||
                    entry.nameSource == ZipArchiveEntry.NameSource.UNICODE_EXTRA_FIELD
            if (isKnown || raw == null) return entry.name
            return CHARSETS.firstNotNullOfOrNull { decode(raw, it) } ?: entry.name
        }

        fun decode(
            bytes: ByteArray,
            charset: Charset,
        ): String? =
            try {
                charset
                    .newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes))
                    .toString()
            } catch (_: CharacterCodingException) {
                null
            }
    }
}

private class SevenZipPatchArchive(
    file: Path,
) : PatchArchive {
    private val archive =
        SevenZFile
            .builder()
            .setPath(file)
            .setMaxMemoryLimitKiB(
                (Runtime.getRuntime().maxMemory() / 2 / 1024).coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
            ).get()

    override val files: List<ArchiveFile>

    init {
        try {
            files =
                archive.entries.filterNot { it.isDirectory }.map {
                    // These ask to delete a file.
                    if (it.isAntiItem) throw PatchException.UnsupportedCompression()
                    val name = it.name ?: throw PatchException.DamagedArchive()
                    val attributes = if (it.hasWindowsAttributes) it.windowsAttributes else 0
                    val isUnix = attributes and UNIX_EXTENSION != 0
                    if (isUnix &&
                        (attributes ushr 16) and UNIX_TYPE == UNIX_SYMLINK
                    ) {
                        throw PatchException.UnsafePath(name)
                    }
                    ArchiveFile(name, it.size, if (it.hasCrc) it.crcValue else null)
                }
        } catch (e: Exception) {
            archive.close()
            throw e
        }
    }

    override suspend fun read(onFile: suspend (ArchiveFile, InputStream) -> Unit) {
        // One after the other, because jumping around unpacks everything before a file again.
        val remaining = files.iterator()
        while (true) {
            val entry = translatingErrors { archive.nextEntry } ?: break
            if (entry.isDirectory) continue
            onFile(remaining.next(), CurrentEntry(archive))
        }
    }

    override fun close() = archive.close()

    private class CurrentEntry(
        private val archive: SevenZFile,
    ) : InputStream() {
        override fun read() = archive.read()

        override fun read(
            bytes: ByteArray,
            offset: Int,
            length: Int,
        ) = archive.read(bytes, offset, length)
    }

    private companion object {
        const val UNIX_EXTENSION = 0x8000
        const val UNIX_TYPE = 0xF000
        const val UNIX_SYMLINK = 0xA000
    }
}
