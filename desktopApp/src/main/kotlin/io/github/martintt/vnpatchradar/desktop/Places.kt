package io.github.martintt.vnpatchradar.desktop

import com.sun.jna.platform.win32.KnownFolders
import com.sun.jna.platform.win32.Shell32Util
import com.sun.jna.platform.win32.Win32Exception
import java.io.File
import java.io.IOException
import java.nio.file.Path
import kotlin.io.path.exists
import kotlin.io.path.isDirectory
import kotlin.io.path.readLines

internal val IS_WINDOWS = System.getProperty("os.name").startsWith("Windows")

/** Where browsers save files. */
internal fun downloadFolder(): Path {
    val home = Path.of(System.getProperty("user.home"))
    val folder =
        if (IS_WINDOWS) {
            try {
                Shell32Util.getKnownFolderPath(KnownFolders.FOLDERID_Downloads)?.let(Path::of)
            } catch (_: Win32Exception) {
                null
            }
        } else {
            val config = System.getenv("XDG_CONFIG_HOME")?.ifBlank { null }?.let(Path::of) ?: home.resolve(".config")
            linuxDownloadFolder(config.resolve("user-dirs.dirs"), home)
        }
    return listOfNotNull(folder, home.resolve("Downloads")).firstOrNull { it.isDirectory() } ?: home
}

/** Its name depends on the language of the system. */
internal fun linuxDownloadFolder(
    settings: Path,
    home: Path,
): Path? {
    val lines =
        try {
            if (settings.exists()) settings.readLines() else return null
        } catch (_: IOException) {
            return null
        }
    val value = lines.firstNotNullOfOrNull { Regex("""\s*XDG_DOWNLOAD_DIR="(.+)"\s*""").matchEntire(it) } ?: return null
    return Path.of(value.groupValues[1].replace("\$HOME", home.toString()))
}

/** The home folder and all drives. On the Deck, SD cards are one or two levels below `/run/media`. */
internal fun storagePlaces(): List<Path> {
    val media =
        File("/run/media").takeUnless { IS_WINDOWS }?.listFiles().orEmpty().flatMap {
            listOf(it) +
                it.listFiles().orEmpty()
        }
    return listOf(Path.of(System.getProperty("user.home"))) +
        (media.filter { it.isDirectory } + File.listRoots()).map { it.toPath() }
}
