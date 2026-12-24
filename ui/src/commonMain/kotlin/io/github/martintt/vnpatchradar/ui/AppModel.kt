package io.github.martintt.vnpatchradar.ui

import io.github.martintt.vnpatchradar.core.DetectionProblem
import io.github.martintt.vnpatchradar.core.GameDetector
import io.github.martintt.vnpatchradar.core.InstalledGame
import io.github.martintt.vnpatchradar.core.Patch
import io.github.martintt.vnpatchradar.core.PatchSource
import io.github.martintt.vnpatchradar.core.PatchTarget
import io.github.martintt.vnpatchradar.core.Store
import io.github.martintt.vnpatchradar.core.VisualNovel
import io.github.martintt.vnpatchradar.core.artwork.ArtworkSource
import io.github.martintt.vnpatchradar.core.artwork.ArtworkTarget
import io.github.martintt.vnpatchradar.core.identify.Identification
import io.github.martintt.vnpatchradar.core.identify.IdentificationResult
import io.github.martintt.vnpatchradar.core.identify.StoreRelease
import io.github.martintt.vnpatchradar.core.match.ManualMatch
import io.github.martintt.vnpatchradar.core.match.MatchStore
import io.github.martintt.vnpatchradar.core.settings.Settings
import io.github.martintt.vnpatchradar.core.settings.SettingsStore
import io.github.martintt.vnpatchradar.core.vndb.VisualNovelSearchResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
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
 * @property matchedByHand true when the user said which visual novel it is.
 */
data class LibraryGame(
    val game: InstalledGame,
    val visualNovel: VisualNovel,
    val releases: List<StoreRelease>,
    val patches: List<Patch>?,
    val matchedByHand: Boolean = false,
) {
    val id get() = "${game.key}/${visualNovel.vndbId}"

    /** The name used by the store, unless the game is a bundle or GameNative replaced characters in its name. */
    val title: String
        get() {
            val isBundle = releases.any { it.visualNovels.size > 1 }
            return if (isBundle || '_' in game.title) visualNovel.title else game.title
        }
}

/**
 * The search for the visual novel that [game] is.
 *
 * @property searched the text that was searched for last.
 * @property results null until VNDB has answered.
 */
data class Matching(
    val game: InstalledGame,
    val searched: String,
    val searching: Boolean = true,
    val results: List<VisualNovelSearchResult>? = null,
    val problem: Exception? = null,
)

/**
 * @property notChecked games that could not be looked up, so they may be visual novels.
 * @property hidden games that are not visual novels, according to the user.
 * @property matching set while the user looks for the visual novel that a game is.
 * @property patching set while the user installs or undoes a patch.
 * @property download set after the page of a patch was opened.
 * @property installed the patches that this app installed, for all games.
 * @property installedUnknown true when that list could not be read.
 * @property notRecovered titles of patches whose interrupted install or undo could not be cleaned up.
 * @property update a newer version of this app.
 * @property updateCheck set after the user asked for a newer version.
 * @property artwork the address of a wide picture for the IDs of games that have one.
 * @property lookupProblem why VNDB could not be asked about everything.
 * @property selectedId the [LibraryGame] whose patches are shown.
 * @property detailsOpen whether the user went from the library to the patches of the selected game.
 */
data class AppState(
    val settings: Settings,
    val scanning: Boolean = false,
    val library: List<LibraryGame> = emptyList(),
    val artwork: Map<String, String> = emptyMap(),
    val unidentified: List<InstalledGame> = emptyList(),
    val notChecked: List<InstalledGame> = emptyList(),
    val hidden: List<InstalledGame> = emptyList(),
    val detectionProblems: List<DetectionProblem> = emptyList(),
    val lookupProblem: Exception? = null,
    val section: Section = Section.LIBRARY,
    val selectedId: String? = null,
    val detailsOpen: Boolean = false,
    val matching: Matching? = null,
    val patching: Patching? = null,
    val download: ExpectedDownload? = null,
    val installed: List<InstalledPatchInfo> = emptyList(),
    val installedUnknown: Boolean = false,
    val notRecovered: List<String> = emptyList(),
    val update: AvailableUpdate? = null,
    val updateCheck: UpdateCheck? = null,
) {
    /** The IDs of the patches that the [game] has, as far as this app knows. */
    fun installedIn(game: LibraryGame): Set<String> {
        val byThisApp = installed.filter { it.gameKey == game.game.key }.map { it.patchId }
        val marked =
            game.patches
                .orEmpty()
                .map { it.id }
                .filter { Settings.markOf(game.game.key, it) in settings.installedElsewhere }
        return (byThisApp + marked).toSet()
    }

    /** While this is so, the device should stay awake. */
    val isChangingFiles get() =
        patching?.step?.let {
            it.isBusy || it is PatchingStep.Downloading ||
                it is PatchingStep.Preparing
        } ==
            true
}

/**
 * Holds what the screens show, and does what they ask for.
 *
 * @param patchingService null on devices where patches cannot be installed.
 * @param updater null where the app cannot update itself.
 * @param artwork finds wide pictures of the games.
 */
class AppModel(
    private val detector: GameDetector,
    private val identify: suspend (List<InstalledGame>) -> IdentificationResult,
    private val searchVisualNovels: suspend (String) -> List<VisualNovelSearchResult>,
    private val matchStore: MatchStore,
    private val patchSource: PatchSource,
    private val settingsStore: SettingsStore,
    private val scope: CoroutineScope,
    patchingService: PatchingService? = null,
    updater: AppUpdater? = null,
    private val artwork: ArtworkSource? = null,
) {
    private val mutableState = MutableStateFlow(AppState(settingsStore.load()))
    val state: StateFlow<AppState> = mutableState.asStateFlow()

    /** Null on devices where patches cannot be installed. */
    val patching = patchingService?.let { PatchingModel(it, mutableState, scope, ::markInstalled) }

    /** Null where the app cannot update itself. */
    val updates = updater?.let { UpdateModel(it, mutableState, scope) }

    private var scan: Job? = null
    private var search: Job? = null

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

        val identified = identify(detected.games.distinctBy { it.key })
        val known = state.value.library.associate { it.id to it.patches }
        val library =
            identified.identifications.flatMap(::toLibrary).map { it.copy(patches = known[it.id]) }
        mutableState.update { old ->
            old.copy(
                library = library,
                unidentified = identified.gamesThatAre<Identification.Unidentified>(),
                notChecked = identified.gamesThatAre<Identification.NotChecked>(),
                hidden = identified.gamesThatAre<Identification.Hidden>(),
                lookupProblem = identified.problem,
            )
        }

        coroutineScope {
            launch { findArtwork(library) }
            val found = patchSource.findPatches(library.map { it.target })
            mutableState.update { old ->
                old.copy(
                    library = library.map { it.copy(patches = found.patches[it.target]) },
                    lookupProblem = identified.problem ?: found.problem,
                )
            }
        }
    }

    private suspend fun findArtwork(library: List<LibraryGame>) {
        val targets =
            library.filter { it.id !in state.value.artwork }.associateWith { entry ->
                val steamId = entry.game.storeId.takeIf { entry.game.store == Store.STEAM }
                ArtworkTarget(steamId, entry.visualNovel.vndbId)
            }
        if (artwork == null || targets.isEmpty()) return
        val found = artwork.find(targets.values.toList())
        val pictures = targets.mapNotNull { (entry, target) -> found[target]?.let { entry.id to it } }
        mutableState.update { it.copy(artwork = it.artwork + pictures) }
    }

    private fun toLibrary(found: Identification): List<LibraryGame> =
        when (found) {
            is Identification.Identified -> {
                found.visualNovels.map { visualNovel ->
                    val releases = found.releases.filter { visualNovel in it.visualNovels }
                    LibraryGame(found.game, visualNovel, releases, patches = null)
                }
            }

            is Identification.Matched -> {
                listOf(LibraryGame(found.game, found.visualNovel, found.releases, patches = null, matchedByHand = true))
            }

            else -> {
                emptyList()
            }
        }

    private inline fun <reified T : Identification> IdentificationResult.gamesThatAre() =
        identifications.filterIsInstance<T>().map { it.game }

    private val LibraryGame.target get() = PatchTarget(visualNovel, game.store, releases)

    fun changeSettings(change: (Settings) -> Settings) {
        val settings = change(state.value.settings)
        mutableState.update { it.copy(settings = settings) }
        settingsStore.save(settings)
    }

    /** Remembers whether a game has a patch that this app did not install. */
    fun markInstalled(
        gameKey: String,
        patchId: String,
        isInstalled: Boolean,
    ) = changeSettings {
        val mark = Settings.markOf(gameKey, patchId)
        val marks = it.installedElsewhere
        it.copy(installedElsewhere = if (isInstalled) marks + mark else marks - mark)
    }

    /** Opens the search for the visual novel that [game] is, starting with its title. */
    fun startMatching(game: InstalledGame) {
        // GameNative writes this for characters that a file name cannot have.
        val title = game.title.replace('_', ' ')
        mutableState.update { it.copy(matching = Matching(game, title)) }
        search(title)
    }

    fun search(text: String) {
        val game = state.value.matching?.game ?: return
        search?.cancel()
        mutableState.update { it.copy(matching = Matching(game, text)) }
        search =
            scope.launch {
                val answer =
                    try {
                        Matching(game, text, searching = false, results = searchVisualNovels(text))
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Matching(game, text, searching = false, problem = e)
                    }
                mutableState.update { it.copy(matching = answer) }
            }
    }

    private fun stopMatching() {
        search?.cancel()
        mutableState.update { it.copy(matching = null) }
    }

    /** Remembers which visual novel the game is, and shows its patches. */
    fun link(visualNovel: VisualNovel) {
        val game = state.value.matching?.game ?: return
        matchStore.save(game, ManualMatch.Linked(visualNovel))
        val entry = LibraryGame(game, visualNovel, emptyList(), patches = null, matchedByHand = true)
        settle(game) {
            it.copy(
                library = it.library + entry,
                section = Section.LIBRARY,
                selectedId = entry.id,
                detailsOpen = true,
            )
        }
    }

    /** Remembers that the game is not a visual novel. */
    fun hide() {
        val game = state.value.matching?.game ?: return
        matchStore.save(game, ManualMatch.NotVisualNovel)
        settle(game) { it.copy(hidden = (it.hidden + game).sortedBy { game -> game.title.lowercase() }) }
    }

    /** Forgets what the user said about the [game]. */
    fun forget(game: InstalledGame) {
        matchStore.remove(game)
        settle(game) { it.copy(unidentified = it.unidentified + game, detailsOpen = false) }
    }

    /** Takes the game from where it was and shows the [change] at once. The scan then adds the rest. */
    private fun settle(
        game: InstalledGame,
        change: (AppState) -> AppState,
    ) {
        stopMatching()
        mutableState.update { old ->
            change(
                old.copy(
                    library = old.library.filterNot { it.game.key == game.key },
                    unidentified = old.unidentified - game,
                    notChecked = old.notChecked - game,
                    hidden = old.hidden - game,
                ),
            )
        }
        scan(restart = true)
    }

    /** Does nothing while files are being changed. */
    fun show(section: Section) {
        if (patching?.close() == false) return
        stopMatching()
        mutableState.update { it.copy(section = section, detailsOpen = false) }
    }

    /** Shows the section [step] places further, for the shoulder buttons. */
    fun showNext(step: Int) = show(Section.entries[(state.value.section.ordinal + step).mod(Section.entries.size)])

    /** Shows the patches of the game where they are next to the library, without leaving the library. */
    fun select(gameId: String) = mutableState.update { it.copy(selectedId = gameId) }

    fun open(gameId: String) = mutableState.update { it.copy(selectedId = gameId, detailsOpen = true) }

    /** Returns false when there is nothing to go back to. */
    fun back(): Boolean {
        val now = state.value
        when {
            now.patching != null -> patching?.back()
            now.matching != null -> stopMatching()
            now.detailsOpen -> mutableState.update { it.copy(detailsOpen = false) }
            now.section != Section.LIBRARY -> show(Section.LIBRARY)
            else -> return false
        }
        return true
    }
}
