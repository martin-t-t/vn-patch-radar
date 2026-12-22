package io.github.martintt.vnpatchradar.desktop

import java.nio.file.Path

private const val FOLDER = "vn-patch-radar"

/** Where the app keeps its settings and cache, following the habits of the system. */
internal fun dataFolder(
    isWindows: Boolean = System.getProperty("os.name").startsWith("Windows"),
    home: String = System.getProperty("user.home"),
    environment: (String) -> String? = System::getenv,
): Path {
    val parent =
        if (isWindows) {
            environment("LOCALAPPDATA")?.ifBlank { null }?.let { Path.of(it) } ?: Path.of(home, "AppData", "Local")
        } else {
            environment("XDG_DATA_HOME")?.ifBlank { null }?.let { Path.of(it) } ?: Path.of(home, ".local", "share")
        }
    return parent.resolve(FOLDER)
}
