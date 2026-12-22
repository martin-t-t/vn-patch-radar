package io.github.martintt.vnpatchradar.patcher

import org.apache.commons.compress.archivers.sevenz.SevenZOutputFile
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createParentDirectories
import kotlin.io.path.invariantSeparatorsPathString
import kotlin.io.path.isDirectory
import kotlin.io.path.readText
import kotlin.io.path.relativeTo
import kotlin.io.path.writeText

internal fun zip(
    file: Path,
    vararg files: Pair<String, String>,
    charset: String? = null,
): Path {
    ZipArchiveOutputStream(file).use { zip ->
        if (charset != null) {
            zip.encoding = charset
            zip.setUseLanguageEncodingFlag(false)
        }
        files.forEach { (name, text) ->
            zip.putArchiveEntry(ZipArchiveEntry(name))
            zip.write(text.encodeToByteArray())
            zip.closeArchiveEntry()
        }
    }
    return file
}

internal fun sevenZip(
    file: Path,
    vararg files: Pair<String, String>,
    password: String? = null,
): Path {
    val archive =
        if (password ==
            null
        ) {
            SevenZOutputFile(file.toFile())
        } else {
            SevenZOutputFile(file.toFile(), password.toCharArray())
        }
    archive.use {
        files.forEach { (name, text) ->
            it.putArchiveEntry(
                org.apache.commons.compress.archivers.sevenz
                    .SevenZArchiveEntry()
                    .apply { this.name = name },
            )
            it.write(text.encodeToByteArray())
            it.closeArchiveEntry()
        }
    }
    return file
}

internal fun Path.put(
    name: String,
    text: String,
): Path = resolve(name).createParentDirectories().also { it.writeText(text) }

/** All files with their text, and folders with a slash at the end. */
internal fun Path.content(): Map<String, String?> =
    Files.walk(this).use { paths ->
        paths
            .filter { it != this }
            .toList()
            .associate {
                val name = it.relativeTo(this).invariantSeparatorsPathString
                if (it.isDirectory()) "$name/" to null else name to it.readText()
            }
    }
