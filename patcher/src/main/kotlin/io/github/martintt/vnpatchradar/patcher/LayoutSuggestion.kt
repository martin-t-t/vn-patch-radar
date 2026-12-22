package io.github.martintt.vnpatchradar.patcher

/**
 * Where a patch probably belongs.
 *
 * @property isCertain false when the user should check it.
 * @property archiveFolders and [gameFolders] are all that can be chosen instead, without the main folder.
 */
data class LayoutSuggestion(
    val layout: Layout,
    val isCertain: Boolean,
    val archiveFolders: List<String>,
    val gameFolders: List<String>,
)

/** A name that a game has more often than this, such as `index.txt`, says nothing about the place. */
private const val MAX_SAME_NAMES = 20

/**
 * Compares the names in the archive with those in the game. A patch mostly replaces files, and these show where
 * everything belongs.
 */
internal fun suggestLayout(
    patch: List<List<String>>,
    gameFiles: List<List<String>>,
    gameFolders: List<List<String>>,
): Pair<Layout, Boolean> {
    val byName = gameFiles.groupBy { it.last().lowercase() }
    val votes = mutableMapOf<Layout, Int>()
    patch.forEach { path ->
        val places = byName[path.last().lowercase()].orEmpty().takeIf { it.size <= MAX_SAME_NAMES }.orEmpty()
        val lengths = places.associateWith { sameEnd(path, it) }
        // "data/a.txt" belongs to "data/a.txt" rather than to "old/a.txt".
        val longest = lengths.values.maxOrNull()
        lengths.filterValues { it == longest }.forEach { (place, same) ->
            val layout = Layout(path.dropLast(same).joinToString("/"), place.dropLast(same).joinToString("/"))
            votes[layout] = (votes[layout] ?: 0) + 1
        }
    }
    val ranked =
        votes.keys.sortedWith(
            compareByDescending<Layout> { votes.getValue(it) }
                .thenByDescending { countIn(it.archiveFolder, patch) }
                .thenBy { it.gameFolder.length },
        )
    val best = ranked.firstOrNull() ?: return layoutByFolders(patch, gameFolders)
    val second = ranked.getOrNull(1)
    val isClear = second == null || votes.getValue(best) > votes.getValue(second)
    return best to (isClear && countIn(best.archiveFolder, patch) * 2 > patch.size)
}

/** For a patch that only adds files. Leaves out folders around everything, unless the game has them too. */
private fun layoutByFolders(
    patch: List<List<String>>,
    gameFolders: List<List<String>>,
): Pair<Layout, Boolean> {
    val known = gameFolders.filter { it.size == 1 }.map { it.single().lowercase() }.toSet()
    val around = mutableListOf<String>()
    while (true) {
        val next = patch.map { it.dropLast(1).drop(around.size).firstOrNull() }.distinct().singleOrNull() ?: break
        if (next.lowercase() in known) break
        around += next
    }
    val hasKnownFolder = patch.any { it.size > around.size + 1 && it[around.size].lowercase() in known }
    return Layout(around.joinToString("/")) to hasKnownFolder
}

private fun sameEnd(
    path: List<String>,
    other: List<String>,
): Int =
    path
        .asReversed()
        .zip(other.asReversed())
        .takeWhile { (a, b) -> a.equals(b, ignoreCase = true) }
        .size

private fun countIn(
    folder: String,
    patch: List<List<String>>,
): Int {
    val parts = if (folder.isEmpty()) emptyList() else folder.split('/')
    return patch.count { it.size > parts.size && it.subList(0, parts.size) == parts }
}

internal fun foldersOf(files: List<List<String>>): List<String> =
    files
        .flatMap { path -> (1 until path.size).map { path.take(it).joinToString("/") } }
        .distinct()
        .sortedBy { it.lowercase() }
