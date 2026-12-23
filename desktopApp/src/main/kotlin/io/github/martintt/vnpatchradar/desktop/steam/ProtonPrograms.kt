package io.github.martintt.vnpatchradar.desktop.steam

import io.github.martintt.vnpatchradar.core.InstalledGame
import io.github.martintt.vnpatchradar.core.Store
import io.github.martintt.vnpatchradar.core.steam.VdfException
import io.github.martintt.vnpatchradar.core.steam.VdfObject
import io.github.martintt.vnpatchradar.core.steam.parseVdf
import io.github.martintt.vnpatchradar.patching.ProgramRunner
import io.github.martintt.vnpatchradar.ui.PatchingException
import io.github.martintt.vnpatchradar.ui.PatchingProblem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.IOException
import java.nio.file.Path
import kotlin.io.path.exists
import kotlin.io.path.isDirectory
import kotlin.io.path.isRegularFile
import kotlin.io.path.readLines
import kotlin.io.path.readText
import kotlin.time.Duration.Companion.milliseconds

/**
 * Starts Windows programs on Linux in the same place where Steam runs the game: its Proton prefix, with the version of
 * Proton and the runtime that it used last. This is how Steam does it, but it is not documented.
 */
internal class ProtonPrograms(
    private val findSteam: () -> Path? = ::findSteamFolder,
) : ProgramRunner {
    /** What is needed to start a program for a game. */
    private class Place(
        val appId: String,
        val game: Path,
        val steam: Path,
        val libraries: List<Path>,
        val prefix: Path,
        val proton: Path,
    )

    /** One for Linux does not depend on what Proton can do. */
    override fun choose(programs: List<String>) = programs.find { !isWindows(it) } ?: programs.firstOrNull()

    private fun isWindows(program: String) = program.endsWith(".exe", ignoreCase = true)

    /** Proton shows the whole system as drive Z. */
    override fun folderFor(
        game: InstalledGame,
        program: String,
    ) = if (isWindows(program)) {
        "Z:" + "${placeOf(game).game}".replace('/', '\\')
    } else {
        game.folder ?: throw PatchingException(PatchingProblem.GAME_MISSING)
    }

    private fun placeOf(game: InstalledGame): Place {
        val folder = game.folder?.let(::toPathOrNull) ?: throw PatchingException(PatchingProblem.GAME_MISSING)
        val steam = findSteam()
        val appId = game.storeId
        val library = folder.parent?.parent?.parent
        // The user can add other games to Steam, but which prefix those use is not known.
        if (steam == null || appId == null || game.store != Store.STEAM || library == null) {
            throw PatchingException(PatchingProblem.NOT_FROM_STEAM)
        }
        val prefix = library.resolve("steamapps/compatdata/$appId")
        val proton = protonOf(prefix) ?: throw PatchingException(PatchingProblem.NO_PROTON)
        return Place(appId, folder, steam, (librariesOf(steam) + steam + library).distinct(), prefix, proton)
    }

    /** Proton writes down where its files are, such as `<folder of Proton>/files/share/fonts/`. */
    private fun protonOf(prefix: Path): Path? {
        val info = prefix.resolve("config_info")
        if (!info.exists() || !prefix.resolve("pfx").isDirectory()) return null
        val lines =
            try {
                info.readLines()
            } catch (_: IOException) {
                return null
            }
        return lines
            .filter { it.startsWith("/") }
            .mapNotNull(::toPathOrNull)
            .flatMap { path -> generateSequence(path) { it.parent } }
            .firstOrNull { it.resolve("proton").isRegularFile() }
    }

    private fun librariesOf(steam: Path): List<Path> =
        read(steam.resolve("steamapps/libraryfolders.vdf"))
            ?.child("libraryfolders")
            ?.children
            ?.mapNotNull { it.text("path")?.let(::toPathOrNull) }
            .orEmpty()

    /** The command, as Steam builds it from the manifests of Proton and of the runtime that it needs. */
    internal fun commandFor(
        program: Path,
        game: InstalledGame,
    ): List<String> = commandFor(program, placeOf(game))

    private fun commandFor(
        program: Path,
        place: Place,
    ): List<String> {
        val runtimeId = manifestOf(place.proton)?.text("require_tool_appid")
        val runtime = runtimeId?.let { findTool(it, place.libraries) }
        val entry =
            runtime?.let { folder ->
                manifestOf(folder)?.text("commandline")?.let { command ->
                    val parts = command.replace("%verb%", VERB).split(' ').filter { it.isNotEmpty() }
                    listOf("$folder/${parts.first().removePrefix("/")}") + parts.drop(1)
                }
            }
        return entry.orEmpty() + listOf("${place.proton}/proton", VERB, "$program")
    }

    private fun manifestOf(tool: Path) = read(tool.resolve("toolmanifest.vdf"))?.child("manifest")

    private fun findTool(
        appId: String,
        libraries: List<Path>,
    ): Path? =
        libraries.firstNotNullOfOrNull { library ->
            val apps = library.resolve("steamapps")
            read(apps.resolve("appmanifest_$appId.acf"))
                ?.child("AppState")
                ?.text("installdir")
                ?.let { apps.resolve("common").resolve(it) }
                ?.takeIf { it.isDirectory() }
        }

    override suspend fun run(
        program: Path,
        game: InstalledGame,
    ) = withContext(Dispatchers.IO) {
        val place = if (isWindows("$program")) placeOf(game) else null
        val builder =
            ProcessBuilder(place?.let { commandFor(program, it) } ?: listOf("$program"))
                .directory(program.parent.toFile())
                .redirectErrorStream(true)
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
        with(builder.environment()) {
            // They are for this app, or for the overlay of Steam, and break other programs.
            keys -= setOf("LD_LIBRARY_PATH", "LD_PRELOAD", "APPDIR", "APPIMAGE", "ARGV0", "OWD")
            // Says that a game runs. Proton then stops with an error when it does not reach Steam.
            keys -= "SteamGameId"
            if (place != null) {
                this["STEAM_COMPAT_DATA_PATH"] = "${place.prefix}"
                this["STEAM_COMPAT_CLIENT_INSTALL_PATH"] = "${place.steam}"
                this["STEAM_COMPAT_INSTALL_PATH"] = "${place.game}"
                this["STEAM_COMPAT_LIBRARY_PATHS"] = place.libraries.joinToString(":") { "$it/steamapps" }
                // The runtime hides everything else.
                this["STEAM_COMPAT_MOUNTS"] = "${program.parent}"
                this["STEAM_COMPAT_APP_ID"] = place.appId
                this["SteamAppId"] = place.appId
            }
        }
        val process =
            try {
                builder.start()
            } catch (e: IOException) {
                throw PatchingException(PatchingProblem.NOT_STARTED, e.message, e)
            }
        while (process.isAlive) delay(300.milliseconds)
    }

    private fun read(file: Path): VdfObject? =
        try {
            if (file.exists()) parseVdf(file.readText()) else null
        } catch (_: IOException) {
            null
        } catch (_: VdfException) {
            null
        }

    private companion object {
        /** Waits until nothing else runs in the prefix, such as the game. */
        const val VERB = "waitforexitandrun"
    }
}
