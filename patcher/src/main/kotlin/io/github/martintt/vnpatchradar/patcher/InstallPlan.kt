package io.github.martintt.vnpatchradar.patcher

import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path

/**
 * Which part of the archive goes where. Paths use `/`.
 *
 * @property archiveFolder only the files in this folder of the archive are installed; empty for all.
 * @property gameFolder where in the folder of the game they go; empty for the folder itself.
 */
data class Layout(
    val archiveFolder: String = "",
    val gameFolder: String = "",
)

/**
 * @property source the path in the archive.
 * @property target the path in the folder of the game, with `/`.
 * @property replaces whether the game has this file already.
 */
data class PlannedFile(
    val source: String,
    val target: String,
    val size: Long,
    val replaces: Boolean,
)

/**
 * What installing an archive would change.
 *
 * @property skipped how many files of the archive are outside [Layout.archiveFolder].
 */
data class InstallPlan(
    val archive: Path,
    val game: Path,
    val layout: Layout,
    val files: List<PlannedFile>,
    val skipped: Int,
)

/** Used inside the folder of the game while files are prepared. */
internal const val STAGING_FOLDER = ".vn-patch-radar"

internal fun planInstall(
    archive: Path,
    files: List<ArchiveFile>,
    game: Path,
    layout: Layout,
): InstallPlan {
    val from = if (layout.archiveFolder.isEmpty()) emptyList() else safeParts(layout.archiveFolder)
    val to = if (layout.gameFolder.isEmpty()) emptyList() else safeParts(layout.gameFolder)
    val paths = files.map { it to safeParts(it.name) }
    val wanted = paths.filter { (_, parts) -> parts.size > from.size && parts.subList(0, from.size) == from }
    val places = GamePlaces(game)
    val planned =
        wanted.map { (file, parts) ->
            val place = places.find(to + parts.drop(from.size), file.name)
            PlannedFile(file.name, place.path, file.size, place.exists)
        }
    if (planned.isEmpty()) throw PatchException.NothingToInstall()
    return InstallPlan(archive, game, layout, planned, skipped = files.size - planned.size)
}

private val FORBIDDEN = Regex("""[<>:"|?*\x00-\x1F]""")
private val RESERVED = Regex("""(con|prn|aux|nul|com\d|lpt\d)(\..*)?""", RegexOption.IGNORE_CASE)

/** Splits a path from an archive. Refuses everything that leaves the folder or that Windows gives another meaning. */
internal fun safeParts(path: String): List<String> {
    val parts = path.replace('\\', '/').removePrefix("./").split('/')
    val isSafe =
        parts.none {
            it.isEmpty() ||
                it == "." ||
                it == ".." ||
                it.endsWith('.') ||
                it.endsWith(' ') ||
                it.equals(STAGING_FOLDER, ignoreCase = true) ||
                FORBIDDEN.containsMatchIn(it) ||
                RESERVED.matches(it)
        }
    if (!isSafe) throw PatchException.UnsafePath(path)
    return parts
}

/**
 * Finds where files go in the folder of a game. Like on Windows, case does not matter: on Linux, a second file
 * whose name only differs in case would be ignored by the game.
 */
private class GamePlaces(
    game: Path,
) {
    class Place(
        val path: String,
        val exists: Boolean,
    )

    private class Folder(
        val path: String,
        /** Null when it does not exist yet. */
        val location: Path?,
        names: List<String>,
    ) {
        val folders = mutableMapOf<String, Folder>()
        val usedNames = mutableSetOf<String>()
        val existing = names.groupBy { it.lowercase() }

        fun pathOf(name: String) = if (path.isEmpty()) name else "$path/$name"
    }

    private val realGame = game.toRealPath()
    private val root = Folder("", realGame, namesIn(realGame))

    fun find(
        parts: List<String>,
        source: String,
    ): Place {
        val folder = parts.dropLast(1).fold(root) { parent, name -> folderIn(parent, name, source) }
        val name = parts.last()
        val key = name.lowercase()
        if (!folder.usedNames.add(key) || key in folder.folders) throw PatchException.Conflict(source)
        val existing = existingName(folder, name, source) ?: return Place(folder.pathOf(name), exists = false)
        val location = checkNotNull(folder.location).resolve(existing)
        if (Files.isSymbolicLink(location)) throw PatchException.UnsafePath(source)
        if (!Files.isRegularFile(location, LinkOption.NOFOLLOW_LINKS)) throw PatchException.Conflict(source)
        return Place(folder.pathOf(existing), exists = true)
    }

    private fun folderIn(
        parent: Folder,
        name: String,
        source: String,
    ): Folder {
        val key = name.lowercase()
        if (key in parent.usedNames) throw PatchException.Conflict(source)
        return parent.folders.getOrPut(key) {
            val existing =
                existingName(parent, name, source) ?: return@getOrPut Folder(parent.pathOf(name), null, emptyList())
            val location = checkNotNull(parent.location).resolve(existing)
            if (!Files.isDirectory(location)) throw PatchException.Conflict(source)
            // A link can lead out of the game.
            if (!location.toRealPath().startsWith(realGame)) throw PatchException.UnsafePath(source)
            Folder(parent.pathOf(existing), location, namesIn(location))
        }
    }

    private fun existingName(
        folder: Folder,
        name: String,
        source: String,
    ): String? {
        val names = folder.existing[name.lowercase()] ?: return null
        return names.find { it == name } ?: names.singleOrNull() ?: throw PatchException.Conflict(source)
    }

    private fun namesIn(folder: Path) =
        Files.newDirectoryStream(folder).use { files -> files.map { it.fileName.toString() } }
}
