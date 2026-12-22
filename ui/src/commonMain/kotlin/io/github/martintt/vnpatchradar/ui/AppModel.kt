package io.github.martintt.vnpatchradar.ui

import io.github.martintt.vnpatchradar.core.DetectionProblem
import io.github.martintt.vnpatchradar.core.GameDetector
import io.github.martintt.vnpatchradar.core.InstalledGame
import io.github.martintt.vnpatchradar.core.Patch
import io.github.martintt.vnpatchradar.core.PatchSource
import io.github.martintt.vnpatchradar.core.PatchTarget
import io.github.martintt.vnpatchradar.core.VisualNovel
import io.github.martintt.vnpatchradar.core.identify.Identification
import io.github.martintt.vnpatchradar.core.identify.IdentificationResult
import io.github.martintt.vnpatchradar.core.identify.StoreRelease
import io.github.martintt.vnpatchradar.core.settings.Settings
import io.github.martintt.vnpatchradar.core.settings.SettingsStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class Section { LIBRARY, UNIDENTIFIED, SETTINGS }

/**
 * An installed visual novel. A game that bundles several has one entry for each.
 *
 * @property patches null when nothing is known about them yet.
 */
data class LibraryGame(
    val game: InstalledGame,
    val visualNovel: VisualNovel,
    val releases: List<StoreRelease>,
    val patches: List<Patch>?,
) {
    val id get() = "${game.store}/${game.storeId}/${visualNovel.vndbId}"

    /** The name used by the store, unless the game is a bundle or GameNative replaced characters in its name. */
    val title: String
        get() {
            val isBundle = releases.any { it.visualNovels.size > 1 }
            return if (isBundle || '_' in game.title) visualNovel.title else game.title
        }
}

/**
 * @property notChecked games that could not be looked up, so they may be visual novels.
 * @property lookupProblem why VNDB could not be asked about everything.
 * @property selectedId the [LibraryGame] whose patches are shown.
 * @property detailsOpen whether the user went from the library to the patches of the selected game.
 */
data class AppState(
    val settings: Settings,
    val scanning: Boolean = false,
    val library: List<LibraryGame> = emptyList(),
    val unidentified: List<InstalledGame> = emptyList(),
    val notChecked: List<InstalledGame> = emptyList(),
    val detectionProblems: List<DetectionProblem> = emptyList(),
    val lookupProblem: Exception? = null,
    val section: Section = Section.LIBRARY,
    val selectedId: String? = null,
    val detailsOpen: Boolean = false,
)

/** Holds what the screens show, and does what they ask for. */
class AppModel(
    private val detector: GameDetector,
    private val identify: suspend (List<InstalledGame>) -> IdentificationResult,
    private val patchSource: PatchSource,
    private val settingsStore: SettingsStore,
    private val scope: CoroutineScope,
) {
    private val mutableState = MutableStateFlow(AppState(settingsStore.load()))
    val state: StateFlow<AppState> = mutableState.asStateFlow()

    private var scan: Job? = null

    /**
     * Looks for games and patches. While it is already looking, this does nothing, unless [restart]
     * is set because the place to look in has changed.
     */
    fun scan(restart: Boolean = false) {
        val running = scan?.takeIf { it.isActive }
        if (running != null && !restart) return
        mutableState.update { it.copy(scanning = true) }
        scan =
            scope.launch {
                // Its end says that nothing is scanning, so this has to be set again.
                running?.cancelAndJoin()
                mutableState.update { it.copy(scanning = true) }
                try {
                    findGamesAndPatches()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    mutableState.update { it.copy(lookupProblem = e) }
                } finally {
                    mutableState.update { it.copy(scanning = false) }
                }
            }
    }

    private suspend fun findGamesAndPatches() {
        val detected = detector.detectInstalledGames()
        mutableState.update { it.copy(detectionProblems = detected.problems) }

        val identified = identify(detected.games)
        val known = state.value.library.associate { it.id to it.patches }
        val library =
            identified.identifications.filterIsInstance<Identification.Identified>().flatMap { found ->
                found.visualNovels.map { visualNovel ->
                    val releases = found.releases.filter { visualNovel in it.visualNovels }
                    LibraryGame(
                        found.game,
                        visualNovel,
                        releases,
                        patches = null,
                    ).let { it.copy(patches = known[it.id]) }
                }
            }
        mutableState.update { old ->
            old.copy(
                library = library,
                unidentified =
                    identified.identifications.filterIsInstance<Identification.Unidentified>().map {
                        it.game
                    },
                notChecked =
                    identified.identifications.filterIsInstance<Identification.NotChecked>().map {
                        it.game
                    },
                lookupProblem = identified.problem,
            )
        }

        val found = patchSource.findPatches(library.map { it.target })
        mutableState.update { old ->
            old.copy(
                library = library.map { it.copy(patches = found.patches[it.target]) },
                lookupProblem = identified.problem ?: found.problem,
            )
        }
    }

    private val LibraryGame.target get() = PatchTarget(visualNovel, game.store, releases)

    fun changeSettings(change: (Settings) -> Settings) {
        val settings = change(state.value.settings)
        mutableState.update { it.copy(settings = settings) }
        settingsStore.save(settings)
    }

    fun show(section: Section) = mutableState.update { it.copy(section = section, detailsOpen = false) }

    /** Shows the section [step] places further, for the shoulder buttons. */
    fun showNext(step: Int) = show(Section.entries[(state.value.section.ordinal + step).mod(Section.entries.size)])

    fun open(gameId: String) = mutableState.update { it.copy(selectedId = gameId, detailsOpen = true) }

    /** Returns false when there is nothing to go back to. */
    fun back(): Boolean {
        val now = state.value
        when {
            now.detailsOpen -> mutableState.update { it.copy(detailsOpen = false) }
            now.section != Section.LIBRARY -> show(Section.LIBRARY)
            else -> return false
        }
        return true
    }
}
