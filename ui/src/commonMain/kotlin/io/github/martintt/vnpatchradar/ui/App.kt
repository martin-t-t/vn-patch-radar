package io.github.martintt.vnpatchradar.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import io.github.martintt.vnpatchradar.core.InstalledGame
import io.github.martintt.vnpatchradar.core.Store

const val APP_NAME = "VNPatcher"

/** From this window size on, there is room for larger text and covers. */
private val ROOMY = DpSize(1100.dp, 640.dp)

/**
 * Root of the shared interface.
 *
 * @param keysAreController true on devices such as the Steam Deck, where a controller is mapped to keys.
 * @param gameNative how to connect GameNative, on devices where games come from there.
 * @param canPlay whether games of Steam can be started from here.
 * @param secondScreen whether [SecondScreen] is shown on another display.
 */
@Composable
fun App(
    model: AppModel,
    keysAreController: Boolean = false,
    gameNative: GameNativeSetup? = null,
    secondScreen: SecondScreenState = SecondScreenState.NONE,
    canPlay: Boolean = false,
) = AppTheme {
    val state by model.state.collectAsState()
    var mode by remember {
        mutableStateOf(if (keysAreController) InputMode.CONTROLLER_AS_KEYS else InputMode.POINTER)
    }
    val view = remember { LibraryView() }
    val unidentified = remember { UnidentifiedView() }
    var focusDetails by remember { mutableStateOf(false) }
    val root = remember { FocusRequester() }
    var hasFocus by remember { mutableStateOf(false) }
    var nothingChosen by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    val links = rememberLinks()
    val hasSecondScreen = secondScreen == SecondScreenState.SHOWN

    val items =
        remember(state.library, state.settings, view.search, view.onlyYourLanguages, view.sort) {
            libraryItems(state, view.search, view.onlyYourLanguages, view.sort)
        }

    // Keys only arrive while something has the focus.
    LaunchedEffect(hasFocus, links.qr) { if (!hasFocus && links.qr == null) root.requestFocus() }

    fun back(): Boolean {
        val before = state
        val wentBack = model.back()
        when {
            !wentBack || !mode.showsFocus -> {
                Unit
            }

            before.patching != null -> {
                val hasLeft = model.state.value.patching == null
                if (before.detailsOpen) focusDetails = hasLeft else view.focusSelected = hasLeft
            }

            before.matching != null && before.detailsOpen -> {
                focusDetails = true
            }

            before.matching != null -> {
                unidentified.toFocus = unidentified.opened
            }

            before.detailsOpen -> {
                view.focusSelected = true
            }
        }
        return wentBack
    }

    /** The first arrow press has nowhere to start from, so it goes to the games, or else to the first button. */
    fun moveFocus(direction: FocusDirection): Boolean {
        if (!nothingChosen) return focusManager.moveFocus(direction)
        val onList = !state.detailsOpen && state.matching == null && state.patching == null
        val firstUnidentified = firstUnidentified(state)
        when {
            onList && state.section == Section.LIBRARY && items.isNotEmpty() -> {
                view.focusSelected = true
            }

            onList && state.section == Section.UNIDENTIFIED && firstUnidentified != null -> {
                unidentified.toFocus = firstUnidentified
            }

            else -> {
                return focusManager.moveFocus(FocusDirection.Next)
            }
        }
        return true
    }

    fun onKey(event: KeyEvent): Boolean {
        if (event.type != KeyEventType.KeyDown) return false
        event.key.direction?.let { return moveFocus(it) }
        when (event.key) {
            Key.Escape, Key.ButtonB -> return back()
            Key.ButtonL1 -> model.showNext(-1)
            Key.ButtonR1 -> model.showNext(1)
            Key.ButtonY, Key.F5 -> model.scan()
            else -> return false
        }
        return true
    }

    val patching = state.patching
    val matching = state.matching
    val isSetup = gameNative != null && needsSetup(state)
    val inLibrary = state.section == Section.LIBRARY && matching == null && patching == null && !isSetup
    val opened = state.library.find { it.id == state.selectedId }.takeIf { inLibrary && state.detailsOpen }
    val selected = items.find { it.game.id == state.selectedId } ?: items.firstOrNull()
    val near =
        remember(items, selected) {
            val index = items.indexOf(selected)
            listOfNotNull(items.getOrNull(index + 1), items.getOrNull(index - 1)).map { it.game }
        }
    // The other screen shows the selected game, so it has to be one of those that are shown here.
    LaunchedEffect(selected?.game?.id, view.isFiltered) {
        if (view.isFiltered && opened == null) selected?.let { model.select(it.game.id) }
    }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .onPointerUse { mode = InputMode.POINTER }
            .onPreviewKeyEvent {
                mode = inputModeOf(it, mode, keysAreController)
                false
            }.onKeyEvent(::onKey)
            .onFocusChanged {
                hasFocus = it.hasFocus
                nothingChosen = it.isFocused
            }.focusRequester(root)
            .focusable(),
    ) {
        val roomy = maxWidth >= ROOMY.width && maxHeight >= ROOMY.height
        CompositionLocalProvider(LocalInputMode provides mode, LocalRoomy provides roomy) {
            Backdrop(
                patching?.game ?: opened ?: selected?.game ?: shownGame(state),
                state,
                when {
                    patching != null -> if (patching.step.showsProgress) Shade.BOTTOM else Shade.LEFT
                    opened != null -> Shade.LEFT
                    inLibrary && selected != null && !state.settings.libraryGrid -> Shade.BOTTOM
                    else -> Shade.ALL
                },
                patching?.step?.progress,
                near = if (inLibrary && opened == null) near else emptyList(),
            )
            Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                val update = state.update
                val updates = model.updates
                // Nothing should distract while a game is being patched.
                if (update != null && updates != null && patching == null) UpdateBar(update, updates, links::open)
                if (patching == null && opened == null) {
                    TopBar(state, model::show) {
                        if (inLibrary) {
                            val isGrid = state.settings.libraryGrid
                            IconButton(
                                if (isGrid) Icons.row else Icons.grid,
                                if (isGrid) "Show one row" else "Show all games",
                                {
                                    view.focusSelected = mode.showsFocus
                                    model.changeSettings { it.copy(libraryGrid = !isGrid) }
                                },
                            )
                            IconButton(Icons.search, "Search and sort", { view.showsControls = !view.showsControls })
                            IconButton(
                                Icons.scan,
                                if (state.scanning) "Scanning" else "Scan again",
                                { model.scan() },
                                enabled = !state.scanning,
                            )
                        }
                    }
                }
                Box(Modifier.weight(1f)) {
                    val patchingModel = model.patching
                    when {
                        patching != null && patchingModel != null -> {
                            val page =
                                @Composable {
                                    PatchingScreen(
                                        patching,
                                        patchingModel,
                                        onBack = { back() },
                                        openGameNative = gameNative?.openGameNative,
                                        openLink = { url ->
                                            links.open(url)
                                            patchingModel.openedPage(url)
                                        },
                                        play =
                                            playUrl(patching.game.game)
                                                .takeIf { canPlay }
                                                ?.let { { links.open(it) } },
                                        focusOnShow = mode.showsFocus,
                                    )
                                }
                            if (patching.step.showsProgress) page() else BesideArtwork(page)
                        }

                        matching != null -> {
                            MatchScreen(
                                matching,
                                state,
                                MatchActions(
                                    back = { back() },
                                    search = model::search,
                                    link = {
                                        focusDetails = mode.showsFocus
                                        model.link(it)
                                        // The other screen shows its patches.
                                        if (hasSecondScreen && !mode.showsFocus) model.back()
                                    },
                                    hide =
                                        {
                                            unidentified.toFocus =
                                                unidentified.following.takeIf { mode.showsFocus }
                                            model.hide()
                                        }.takeIf { state.section == Section.UNIDENTIFIED },
                                    unhide = {
                                        unidentified.toFocus = unidentified.following.takeIf { mode.showsFocus }
                                        model.forget(matching.game)
                                    },
                                ),
                                focusOnShow = mode.showsFocus,
                            )
                        }

                        state.section == Section.UNIDENTIFIED -> {
                            UnidentifiedScreen(state, unidentified, model::startMatching)
                        }

                        state.section == Section.SETTINGS -> {
                            SettingsScreen(
                                state.settings,
                                model::changeSettings,
                                links::open,
                                gameNative,
                                secondScreen,
                                model.updates,
                                state.updateCheck,
                            )
                        }

                        gameNative != null && isSetup -> {
                            SetupScreen(state, gameNative, model::scan)
                        }

                        opened != null -> {
                            BesideArtwork {
                                DetailsScreen(
                                    opened,
                                    state,
                                    remember(state) { today() },
                                    detailsActions(
                                        model,
                                        links,
                                        gameNative,
                                        opened,
                                        back = { back() },
                                        removeMatch = {
                                            view.focusSelected = mode.showsFocus
                                            model.forget(it)
                                        },
                                        onDismissDownload = { focusDetails = mode.showsFocus },
                                    ),
                                    focusDetails,
                                    onFocused = { focusDetails = false },
                                    outOfReach = outOfReach(model, gameNative, opened),
                                )
                            }
                        }

                        else -> {
                            fun open(gameId: String) {
                                focusDetails = mode.showsFocus
                                model.open(gameId)
                            }
                            val get = selected?.let { detailsActions(model, links, gameNative, it.game).get }
                            LibraryScreen(
                                state,
                                view,
                                items,
                                selected?.game?.id,
                                hasSecondScreen,
                                LibraryActions(
                                    onOpen = ::open,
                                    onSelect = { gameId ->
                                        // By touch, the other screen already shows the patches. The controller only
                                        // works on this screen, so it needs them here.
                                        val isLarge = state.settings.libraryGrid || gameId == selected?.game?.id
                                        val isShown = isLarge && !hasSecondScreen
                                        if (mode.showsFocus || isShown) open(gameId) else model.select(gameId)
                                    },
                                    onFocus = { if (mode.showsFocus) model.select(it) },
                                    onMove = model::select,
                                    install =
                                        get?.let { install ->
                                            { item ->
                                                model.select(item.game.id)
                                                patchToInstall(item, state)?.let(install)
                                            }
                                        },
                                ),
                            )
                        }
                    }
                }
                hintsFor(state, isSetup).ifEmpty { null }?.let { HintBar(it) }
            }
        }
        links.qr?.let { QrDialog(it.url, it.message, links::closeQr) }
    }
}

private val Section.title
    get() =
        when (this) {
            Section.LIBRARY -> "Library"
            Section.UNIDENTIFIED -> "Unidentified"
            Section.SETTINGS -> "Settings"
        }

/** @param buttons go at the right end. */
@Composable
private fun TopBar(
    state: AppState,
    onShow: (Section) -> Unit,
    buttons: @Composable () -> Unit,
) = Row(
    horizontalArrangement = Arrangement.spacedBy(10.dp),
    verticalAlignment = Alignment.CenterVertically,
    modifier = Modifier.fillMaxWidth().padding(horizontal = margin, vertical = if (LocalRoomy.current) 20.dp else 8.dp),
) {
    Text(APP_NAME, style = Type.heading, color = Palette.text, modifier = Modifier.padding(end = 10.dp))
    Section.entries.forEach { SectionButton(it, state, onShow) }
    Spacer(Modifier.weight(1f))
    buttons()
}

@Composable
private fun SectionButton(
    section: Section,
    state: AppState,
    onShow: (Section) -> Unit,
) {
    val current = section == state.section
    Box(
        contentAlignment = Alignment.Center,
        modifier =
            Modifier
                .heightIn(min = 48.dp)
                .clip(CornerShape)
                .focusRing()
                .semantics { selected = current }
                .clickable(role = Role.Tab) { onShow(section) }
                .padding(horizontal = 10.dp)
                .drawBehind {
                    if (!current) return@drawBehind
                    val y = size.height - 5.dp.toPx()
                    drawLine(Palette.text, Offset(0f, y), Offset(size.width, y), strokeWidth = 3.dp.toPx())
                },
    ) { Text(section.title, style = Type.strong, color = if (current) Palette.text else Palette.muted) }
}

/** Null for games that Steam does not know. */
private fun playUrl(game: InstalledGame) =
    game.storeId?.takeIf { game.store == Store.STEAM }?.let { "steam://rungameid/$it" }
