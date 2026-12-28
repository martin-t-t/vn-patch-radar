package io.github.martintt.vnpatchradar.patcher

import kotlinx.coroutines.runBlocking
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.io.SequenceInputStream
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.deleteIfExists

/**
 * The archives of the French patches by DreamTrad hold their own program, `DT_patcheur-Windows.exe` and
 * `DT_patcheur-Linux`, with its tools, and the files for the game in `patch/`. The program only finds the game in
 * Steam and does one of these, as its public source shows:
 *
 * - it copies `patch/` into the main folder of the game;
 * - it unpacks a ZIP from `patch/` into the game, and copies the rest;
 * - it applies `.xdelta` files to files of the game.
 *
 * This shows the first two as the files that they put into the game, so that they are installed like any other
 * patch, with a backup, also where the program cannot find the game. Patches with `.xdelta` files still need it.
 */
internal object DreamTrad {
    private const val PATCH = "patch/"

    /** Where a ZIP in `patch/` goes, when that is not the main folder of the game. In lower case. */
    private val ZIP_PLACES = mapOf("streamingassets.zip" to "PARANORMASIGHT_Data/StreamingAssets")

    private val String.isProgram get() = '/' !in this && startsWith("DT_patcheur", ignoreCase = true)

    /** @return the [archive] itself when it is not one of DreamTrad, or when only its program can install it. */
    fun recognise(archive: PatchArchive): PatchArchive {
        val names = archive.files.map { it.name.replace('\\', '/') }
        if (names.none { it.isProgram }) return archive
        val patch = names.filter { it.startsWith(PATCH) }
        if (patch.isEmpty() || patch.any { it.ending in DIFFERENCES }) return archive
        return try {
            DreamTradArchive(archive, ZIP_PLACES)
        } catch (e: Throwable) {
            archive.close()
            throw e
        }
    }
}

private val ZIP_START = byteArrayOf('P'.code.toByte(), 'K'.code.toByte(), 3, 4)

/**
 * The files that the program of DreamTrad would put into the game, by their path in it.
 *
 * Each [ArchiveFile] stays the same object, because readers find files by their object or their name.
 */
private class DreamTradArchive(
    private val outer: PatchArchive,
    zipPlaces: Map<String, String>,
) : PatchArchive {
    private val copied: Map<ArchiveFile, ArchiveFile>
    private val unpacked = mutableListOf<Unpacked>()

    private class Unpacked(
        val temporary: Path,
        val archive: PatchArchive,
        val files: Map<ArchiveFile, ArchiveFile>,
    )

    init {
        val inPatch = outer.files.filter { it.name.replace('\\', '/').startsWith("patch/") }
        val (zips, others) = inPatch.partition { it.name.ending == "zip" }
        copied = others.associateWith { ArchiveFile(pathInGame(it.name), it.size, it.crc) }
        try {
            zips.forEach { zip ->
                val name = zip.name.replace('\\', '/')
                val place = zipPlaces[name.substringAfterLast('/').lowercase()]
                unpacked += unpack(zip, place ?: pathInGame(name).substringBeforeLast('/', ""))
            }
        } catch (e: Throwable) {
            // The caller closes the outer archive.
            closeUnpacked()
            throw e
        }
    }

    /** A ZIP inside a ZIP can only be read from its own file. */
    private fun unpack(
        zip: ArchiveFile,
        place: String,
    ): Unpacked {
        val temporary = Files.createTempFile("dreamtrad-", ".zip")
        try {
            requireSpace(temporary.parent, zip.size)
            runBlocking {
                outer.read { file, input ->
                    if (file === zip) {
                        Files.newOutputStream(temporary).use { output ->
                            unpackTo(output, zip, startingLikeAZip(input)) { _, _ -> }
                        }
                    }
                }
            }
            // Never one of DreamTrad again: archives in archives in archives would not end.
            val archive = PatchArchive.openAsItIs(temporary)
            val prefix = if (place.isEmpty()) "" else "$place/"
            val files = archive.files.associateWith { ArchiveFile(prefix + it.name, it.size, it.crc) }
            return Unpacked(temporary, archive, files)
        } catch (e: Throwable) {
            temporary.deleteIfExists()
            throw e
        }
    }

    /** Otherwise a small file that unpacks to a huge one would be written first, and refused then. */
    private fun startingLikeAZip(input: InputStream): InputStream {
        val start = ArchiveInput(input).readNBytesOrLess(ZIP_START.size)
        if (!start.contentEquals(ZIP_START)) throw PatchException.DamagedArchive()
        return SequenceInputStream(ByteArrayInputStream(start), input)
    }

    private fun InputStream.readNBytesOrLess(count: Int): ByteArray {
        val bytes = ByteArray(count)
        var done = 0
        while (done < count) {
            val read = read(bytes, done, count - done)
            if (read < 0) break
            done += read
        }
        return bytes.copyOf(done)
    }

    private fun pathInGame(name: String) = name.replace('\\', '/').removePrefix("patch/")

    override val files = copied.values.toList() + unpacked.flatMap { it.files.values }

    override suspend fun read(onFile: suspend (ArchiveFile, InputStream) -> Unit) {
        outer.read { file, input -> copied[file]?.let { onFile(it, input) } }
        unpacked.forEach { part -> part.archive.read { file, input -> onFile(part.files.getValue(file), input) } }
    }

    override fun close() {
        closeUnpacked()
        outer.close()
    }

    private fun closeUnpacked() =
        unpacked.forEach {
            it.archive.close()
            it.temporary.deleteIfExists()
        }
}
