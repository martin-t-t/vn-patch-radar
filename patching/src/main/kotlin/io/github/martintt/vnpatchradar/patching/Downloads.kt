package io.github.martintt.vnpatchradar.patching

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import java.io.File
import java.nio.file.Path
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** What browsers add to the name of a file that is not complete. */
private val UNFINISHED = listOf("part", "crdownload", "opdownload", "download", "tmp")

/** Changes when a file is written to. */
private data class Version(
    val size: Long,
    val modified: Long,
)

/**
 * Looks at the names, sizes and dates in the [folder] again and again, and never into a file.
 *
 * @param onStarted called once it knows which files are not new.
 * @return files that are new or changed since the start, once they are complete.
 */
internal fun <T> newDownloads(
    folder: () -> Path,
    extensions: Set<String>,
    toEntry: (File) -> T,
    pause: Duration = 2.seconds,
    onStarted: () -> Unit = {},
): Flow<T> =
    flow {
        val directory = folder().toFile()

        fun look(): Map<File, Version> {
            val files = directory.listFiles().orEmpty()
            val names = files.map { it.name }.toSet()
            return files
                // Android's own downloads are hidden until they are complete, and already have the final extension.
                .filter { it.extension.lowercase() in extensions && it.isFile && !it.isHidden }
                // Firefox makes an empty file with the final name first, and writes to another one next to it.
                .filter { file -> file.length() > 0 && UNFINISHED.none { "${file.name}.$it" in names } }
                .associateWith { Version(it.length(), it.lastModified()) }
        }

        val known = look().toMutableMap()
        onStarted()
        var previous = emptyMap<File, Version>()
        while (true) {
            delay(pause)
            val now = look()
            now
                .filter { (file, version) -> known[file] != version && previous[file] == version }
                .entries
                .sortedBy { it.value.modified }
                .forEach { (file, version) ->
                    known[file] = version
                    emit(toEntry(file))
                }
            previous = now
        }
    }.flowOn(Dispatchers.IO)
