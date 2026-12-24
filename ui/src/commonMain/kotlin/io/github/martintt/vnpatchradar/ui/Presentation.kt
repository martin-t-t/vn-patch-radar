package io.github.martintt.vnpatchradar.ui

import io.github.martintt.vnpatchradar.core.DetectionProblem
import io.github.martintt.vnpatchradar.core.EditionMatch
import io.github.martintt.vnpatchradar.core.Patch
import io.github.martintt.vnpatchradar.core.PatchType
import io.github.martintt.vnpatchradar.core.settings.Settings
import io.github.martintt.vnpatchradar.core.vndb.VndbException

/** The patches of one game that the settings let through, each list in the order of the source. */
internal data class PatchGroups(
    val yourLanguages: List<Patch>,
    val restoration: List<Patch>,
    val other: List<Patch>,
    val otherLanguages: List<Patch>,
    val hiddenAdult: Int,
    val hiddenMachineTranslations: Int,
) {
    val count get() = yourLanguages.size + restoration.size + other.size + otherLanguages.size
}

internal fun groupPatches(
    patches: List<Patch>,
    settings: Settings,
): PatchGroups {
    // Translations stay visible with a label, since many visual novels only have adult ones.
    val (adult, allowed) = patches.partition { !settings.showAdult && it.isAdultExtra }
    val (machine, shown) = allowed.partition { !settings.showMachineTranslations && it.machineTranslated }
    val byType = shown.groupBy { it.type }
    val (yours, others) =
        byType[PatchType.LANGUAGE].orEmpty().partition { patch -> patch.languages.any { it in settings.languages } }
    return PatchGroups(
        yourLanguages = yours,
        restoration = byType[PatchType.RESTORATION].orEmpty(),
        other = byType[PatchType.OTHER].orEmpty(),
        otherLanguages = others,
        hiddenAdult = adult.size,
        hiddenMachineTranslations = machine.size,
    )
}

private val Patch.isAdultExtra get() = type == PatchType.RESTORATION || (type == PatchType.OTHER && adult)

internal enum class SortOrder(
    val label: String,
) {
    YOUR_LANGUAGES("Your languages first"),
    TITLE("Title"),
}

internal data class LibraryItem(
    val game: LibraryGame,
    val groups: PatchGroups?,
)

internal fun libraryItems(
    state: AppState,
    search: String,
    onlyYourLanguages: Boolean,
    sort: SortOrder,
): List<LibraryItem> {
    val byTitle = compareBy<LibraryItem> { it.game.title.lowercase() }
    return state.library
        .filter { game ->
            listOf(game.title, game.visualNovel.title).any { it.contains(search.trim(), ignoreCase = true) }
        }.map { game -> LibraryItem(game, game.patches?.let { groupPatches(it, state.settings) }) }
        .filter { !onlyYourLanguages || !it.groups?.yourLanguages.isNullOrEmpty() }
        .sortedWith(
            when (sort) {
                SortOrder.TITLE -> {
                    byTitle
                }

                SortOrder.YOUR_LANGUAGES -> {
                    compareBy<LibraryItem> { it.groups?.yourLanguages.isNullOrEmpty() }.then(byTitle)
                }
            },
        )
}

/** "French", or "your languages" when there are several. */
internal fun Settings.languagesLabel(): String = languages.singleOrNull()?.let(::languageName) ?: "your languages"

/** The game whose patches are shown when nothing else is chosen is the first one. */
internal fun shownGame(state: AppState): LibraryGame? =
    state.library.find { it.id == state.selectedId }
        ?: libraryItems(state, "", onlyYourLanguages = false, SortOrder.YOUR_LANGUAGES).firstOrNull()?.game

/** The patch that can be installed without asking which one. Null when there are several, or it is there already. */
internal fun patchToInstall(
    item: LibraryItem,
    state: AppState,
): Patch? =
    item.groups
        ?.yourLanguages
        ?.singleOrNull()
        ?.takeIf { it.id !in state.installedIn(item.game) }

/** What is below the title of the game that is shown large. */
internal fun heroText(
    item: LibraryItem,
    state: AppState,
): String {
    val groups = item.groups
    val installed = state.installedIn(item.game)
    val yours = groups?.yourLanguages.orEmpty()
    val language = state.settings.languagesLabel()
    return when {
        yours.any { it.id in installed } -> "The patch in $language is installed."
        installed.isNotEmpty() -> "${patchCount(installed.size)} installed."
        groups == null -> if (state.scanning) "Looking for patches." else "The patches are not known yet."
        yours.size > 1 -> "${yours.size} patches in $language."
        yours.singleOrNull()?.editionMatch == EditionMatch.FOR_INSTALLED -> "A patch in $language for your version."
        yours.isNotEmpty() -> "A patch in $language."
        groups.count > 0 -> "Not available in $language yet."
        else -> "No patch is known."
    }
}

/** What is below the cover of a game. */
internal fun tileStatus(
    item: LibraryItem,
    state: AppState,
): String {
    val groups = item.groups
    val available = groups?.yourLanguages.orEmpty().flatMap { it.languages }
    val languages = available.filter { it in state.settings.languages }
    return when {
        state.installedIn(item.game).isNotEmpty() -> "Installed"
        groups == null -> if (state.scanning) "Checking" else "Not checked"
        languages.isNotEmpty() -> languages.distinct().joinToString { languageName(it) }
        groups.count > 0 -> "Other patches"
        else -> "No patch"
    }
}

internal fun patchCount(count: Int) = if (count == 1) "1 patch" else "$count patches"

/** @param today such as `2026-12-22`. */
internal fun Patch.isOut(today: String): Boolean = released?.let { it <= today } ?: false

/** Turns `2019-08-13` into `13 Aug 2019`. */
internal fun readableDate(date: String): String {
    val parts = date.split("-")
    val month = parts.getOrNull(1)?.toIntOrNull()?.let { MONTHS.getOrNull(it - 1) } ?: return parts[0]
    return listOfNotNull(parts.getOrNull(2)?.trimStart('0'), month, parts[0]).joinToString(" ")
}

private val MONTHS = "Jan Feb Mar Apr May Jun Jul Aug Sep Oct Nov Dec".split(" ")

/** What went wrong during the last scan, in words for the user. */
internal fun problemMessages(state: AppState): List<String> {
    val nothingToShow = state.library.isEmpty() || state.library.all { it.patches == null }
    val lookup =
        when (state.lookupProblem) {
            null -> {
                null
            }

            is VndbException.Unreachable -> {
                if (nothingToShow) {
                    "VNDB could not be reached. Check your connection, then scan again."
                } else {
                    "VNDB could not be reached, so you see the last known patches. Check your connection, then scan again."
                }
            }

            is VndbException.Throttled -> {
                "VNDB is busy. Scan again in a few minutes."
            }

            is VndbException.BadResponse -> {
                "VNDB sent an answer this app does not understand. Try again later."
            }

            else -> {
                "The scan stopped because of an unexpected error. Try again."
            }
        }
    val unreadable = state.detectionProblems.filterIsInstance<DetectionProblem.Unreadable>()
    return listOfNotNull(
        "Steam was not found on this device. Install it and start it once, then scan again."
            .takeIf { DetectionProblem.LauncherNotFound in state.detectionProblems },
        "This app can no longer read the folder you chose. Choose it again."
            .takeIf { DetectionProblem.FolderAccessLost in state.detectionProblems },
        "The folder has no list from GameNative yet. Check that Frontend Sync uses this same folder, and that a game is installed."
            .takeIf { DetectionProblem.FolderEmpty in state.detectionProblems },
        "An interrupted install could not be cleaned up: ${state.notRecovered.joinToString()}. Close the game, then start this app again."
            .takeIf { state.notRecovered.isNotEmpty() },
        "It is not known which patches are installed, because this app could not read its own files."
            .takeIf { state.installedUnknown },
        lookup,
    ) +
        state.detectionProblems.filterIsInstance<DetectionProblem.LibraryNotFound>().map {
            "The Steam library ${it.path} is missing. If it is on a drive or SD card, connect it, then scan again."
        } +
        listOfNotNull(
            unreadable.firstOrNull()?.let {
                val others = if (unreadable.size > 1) " and ${unreadable.size - 1} more" else ""
                "Some games may be missing, because the file ${it.path}$others could not be read."
            },
        )
}
