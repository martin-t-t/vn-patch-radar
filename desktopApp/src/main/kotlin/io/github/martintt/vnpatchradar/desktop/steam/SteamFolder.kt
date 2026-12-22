package io.github.martintt.vnpatchradar.desktop.steam

import com.sun.jna.platform.win32.Advapi32Util
import com.sun.jna.platform.win32.Win32Exception
import com.sun.jna.platform.win32.WinReg
import java.nio.file.InvalidPathException
import java.nio.file.Path
import kotlin.io.path.isDirectory

/** The folder Steam is installed in, or null when there is none. */
internal fun findSteamFolder(): Path? {
    val candidates =
        if (System.getProperty("os.name").startsWith("Windows")) {
            windowsCandidates(::readRegistry)
        } else {
            linuxCandidates(Path.of(System.getProperty("user.home")))
        }
    return candidates.firstOrNull { it.resolve("steamapps").isDirectory() }
}

internal fun linuxCandidates(home: Path): List<Path> =
    listOf(
        ".local/share/Steam",
        // Debian and Ubuntu packages install elsewhere, but keep this link.
        ".steam/steam",
        ".var/app/com.valvesoftware.Steam/.local/share/Steam",
    ).map(home::resolve)

internal fun windowsCandidates(readRegistry: (WinReg.HKEY, key: String, value: String) -> String?): List<Path> =
    listOfNotNull(
        readRegistry(WinReg.HKEY_CURRENT_USER, """Software\Valve\Steam""", "SteamPath"),
        readRegistry(WinReg.HKEY_LOCAL_MACHINE, """SOFTWARE\WOW6432Node\Valve\Steam""", "InstallPath"),
    ).filter { it.isNotBlank() }.mapNotNull(::toPathOrNull)

internal fun toPathOrNull(path: String): Path? =
    try {
        Path.of(path)
    } catch (_: InvalidPathException) {
        null
    }

private fun readRegistry(
    root: WinReg.HKEY,
    key: String,
    value: String,
): String? =
    try {
        if (Advapi32Util.registryValueExists(root, key, value)) {
            Advapi32Util.registryGetStringValue(root, key, value)
        } else {
            null
        }
    } catch (_: Win32Exception) {
        null
    }
