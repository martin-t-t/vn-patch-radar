package io.github.martintt.vnpatchradar.desktop.steam

import io.github.martintt.vnpatchradar.core.DetectionProblem
import io.github.martintt.vnpatchradar.core.DetectionResult
import io.github.martintt.vnpatchradar.core.GameDetector
import io.github.martintt.vnpatchradar.core.InstalledGame
import io.github.martintt.vnpatchradar.core.Store
import io.github.martintt.vnpatchradar.core.steam.VdfException
import io.github.martintt.vnpatchradar.core.steam.VdfObject
import io.github.martintt.vnpatchradar.core.steam.parseVdf
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.nio.file.Path
import kotlin.io.path.exists
import kotlin.io.path.isDirectory
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.readBytes

/** Lists the games that Steam has fully installed, in all its libraries. Only reads files. */
class SteamGameDetector internal constructor(
    private val findSteam: () -> Path?,
    private val dispatcher: CoroutineDispatcher,
) : GameDetector {
    constructor() : this(::findSteamFolder, Dispatchers.IO)

    override suspend fun detectInstalledGames(): DetectionResult =
        withContext(dispatcher) {
            val steam = findSteam()
            if (steam == null) {
                DetectionResult(emptyList(), listOf(DetectionProblem.LauncherNotFound))
            } else {
                val problems = mutableListOf<DetectionProblem>()
                val games =
                    findLibraries(steam, problems)
                        .flatMap { readLibrary(it, problems) }
                        .distinctBy { it.storeId }
                        .sortedBy { it.title.lowercase() }
                DetectionResult(games, problems)
            }
        }

    private fun findLibraries(
        steam: Path,
        problems: MutableList<DetectionProblem>,
    ): List<Path> {
        val list = steam.resolve("steamapps/libraryfolders.vdf")
        val listed =
            if (list.exists()) {
                read(list, problems) { root ->
                    root.child("libraryfolders")?.children?.mapNotNull { it.text("path") }
                }.orEmpty()
            } else {
                emptyList()
            }
        val others =
            listed.mapNotNull { text ->
                toPathOrNull(text)?.takeIf { it.isDirectory() }
                    ?: null.also { problems += DetectionProblem.LibraryNotFound(text) }
            }
        // The Steam folder is a library itself, and is normally listed too.
        return (listOf(steam) + others).distinctBy(::realPath)
    }

    private fun readLibrary(
        library: Path,
        problems: MutableList<DetectionProblem>,
    ): List<InstalledGame> {
        val apps = library.resolve("steamapps")
        if (!apps.isDirectory()) return emptyList()
        val manifests =
            try {
                apps.listDirectoryEntries("appmanifest_*.acf")
            } catch (_: IOException) {
                problems += DetectionProblem.Unreadable(apps.toString())
                return emptyList()
            }
        return manifests
            .mapNotNull { file -> read(file, problems, ::toManifest) }
            .filter { it.isFullyInstalled && !it.isTool(apps) }
            .map { InstalledGame(Store.STEAM, it.appId, it.name) }
    }

    /** Null, with a problem added, when the file is damaged or [convert] misses something in it. */
    private fun <T : Any> read(
        file: Path,
        problems: MutableList<DetectionProblem>,
        convert: (VdfObject) -> T?,
    ): T? {
        val content =
            try {
                convert(parseVdf(file.readBytes().decodeToString()))
            } catch (_: IOException) {
                null
            } catch (_: VdfException) {
                null
            }
        if (content == null) problems += DetectionProblem.Unreadable(file.toString())
        return content
    }

    private fun toManifest(root: VdfObject): Manifest? {
        val state = root.child("AppState") ?: return null
        return Manifest(
            appId = state.text("appid") ?: return null,
            name = state.text("name") ?: return null,
            flags = state.text("StateFlags")?.toLongOrNull() ?: return null,
            folder = state.text("installdir").orEmpty(),
        )
    }

    private fun realPath(path: Path): Path =
        try {
            path.toRealPath()
        } catch (_: IOException) {
            path.toAbsolutePath().normalize()
        }

    private class Manifest(
        val appId: String,
        val name: String,
        private val flags: Long,
        private val folder: String,
    ) {
        /** Other bits can be set as well, for example when an update is waiting. */
        val isFullyInstalled get() = flags and FULLY_INSTALLED != 0L

        /** Proton and the Steam runtimes describe themselves in a tool manifest. */
        fun isTool(apps: Path): Boolean =
            appId in TOOLS ||
                toPathOrNull("common/$folder/toolmanifest.vdf")?.let { apps.resolve(it).exists() } ?: false
    }

    private companion object {
        const val FULLY_INSTALLED = 4L

        /** Tools without a tool manifest. */
        val TOOLS =
            setOf(
                // Steamworks Common Redistributables
                "228980",
                // SteamVR
                "250820",
                // Proton BattlEye Runtime
                "1161040",
                // Proton EasyAntiCheat Runtime
                "1826330",
            )
    }
}
