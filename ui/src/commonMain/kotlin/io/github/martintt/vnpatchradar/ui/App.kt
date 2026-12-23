package io.github.martintt.vnpatchradar.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.martintt.vnpatchradar.core.InstalledGame
import io.github.martintt.vnpatchradar.core.Store

const val APP_NAME = "VN Patch Radar"

/** From this window width on, the library and the patches are side by side. */
private val WIDE = 1100.dp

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

    val items = libraryItems(state, view.search, view.onlyYourLanguages, view.sort)

    // Keys only arrive while something has the focus.
    LaunchedEffect(hasFocus, links.qr) { if (!hasFocus && links.qr == null) root.requestFocus() }

    fun back(): Boolean {
        val before = state
        val wentBack = model.back()
        when {
            !wentBack || !mode.showsFocus -> Unit
            before.patching != null -> focusDetails = model.state.value.patching == null
            before.matching != null && before.detailsOpen -> focusDetails = true
            before.matching != null -> unidentified.toFocus = unidentified.opened
            before.detailsOpen -> view.focusSelected = true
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

    CompositionLocalProvider(LocalInputMode provides mode) {
        Column(
            Modifier
                .fillMaxSize()
                .background(Palette.background)
                .safeDrawingPadding()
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
            val update = state.update
            val updates = model.updates
            // Nothing should distract while a game is being patched.
            if (update != null && updates != null && state.patching == null) UpdateBar(update, updates, links::open)
            BoxWithConstraints(Modifier.weight(1f)) {
                val wide = maxWidth >= WIDE && !hasSecondScreen
                val selected =
                    state.library.find { it.id == state.selectedId } ?: items.firstOrNull()?.game.takeIf { wide }
                val today = remember(state) { today() }

                val library = @Composable {
                    LibraryScreen(
                        state,
                        view,
                        items,
                        selected?.id,
                        onOpen = {
                            if (hasSecondScreen && !mode.showsFocus) {
                                model.select(it)
                            } else {
                                // The controller only works on this screen, so it needs the patches here.
                                focusDetails = mode.showsFocus
                                model.open(it)
                            }
                        },
                        onFocus = { if (hasSecondScreen) model.select(it) },
                        onScan = model::scan,
                    )
                }
                val details = @Composable { game: LibraryGame ->
                    val outOfReach =
                        gameNative?.fileAccess?.takeIf { model.patching != null && game.game.folder == null }
                    val canPrepare = outOfReach == FileAccess.ALLOWED && model.patching?.canPrepare == true
                    val forGameNative = outOfReach != null && outOfReach != FileAccess.UNSUPPORTED
                    DetailsScreen(
                        game,
                        state,
                        today,
                        DetailsActions(
                            links::open,
                            links::showQr,
                            back = if (wide) null else ({ back() }),
                            changeMatch = { model.startMatching(it) },
                            removeMatch = {
                                view.focusSelected = mode.showsFocus
                                model.forget(it)
                            },
                            install =
                                model.patching
                                    ?.takeIf { game.game.folder != null || canPrepare }
                                    ?.let { patching -> { patch -> patching.chooseFile(game, patch) } },
                            get =
                                model.patching
                                    ?.takeIf { game.game.folder != null || forGameNative }
                                    ?.let { patching -> { patch -> patching.get(game, patch) } },
                            undo = { model.patching?.askUndo(game, it) },
                            openPatchLink = { patch, url ->
                                model.patching?.expectDownload(game, patch)
                                links.open(url)
                            },
                            checkDownload = { model.patching?.checkDownload() },
                            dismissDownload = {
                                focusDetails = mode.showsFocus
                                model.patching?.dismissDownload()
                            },
                            allowFileAccess = { gameNative?.allowFileAccess?.invoke() },
                        ),
                        focusDetails,
                        onFocused = { focusDetails = false },
                        outOfReach = outOfReach,
                    )
                }
                val matchActions =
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
                                unidentified.toFocus = unidentified.following.takeIf { mode.showsFocus }
                                model.hide()
                            }.takeIf { state.section == Section.UNIDENTIFIED },
                        unhide = {
                            unidentified.toFocus = unidentified.following.takeIf { mode.showsFocus }
                            state.matching?.let { model.forget(it.game) }
                        },
                    )
                val content = @Composable {
                    when (state.section) {
                        Section.LIBRARY -> {
                            when {
                                gameNative != null && needsSetup(state) -> SetupScreen(state, gameNative, model::scan)
                                !wide && state.detailsOpen && selected != null -> details(selected)
                                else -> library()
                            }
                        }

                        Section.UNIDENTIFIED -> {
                            UnidentifiedScreen(state, unidentified, model::startMatching)
                        }

                        Section.SETTINGS -> {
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
                    }
                }

                val matchOr = @Composable { other: @Composable () -> Unit ->
                    val matching = state.matching
                    val patching = state.patching
                    val patchingModel = model.patching
                    when {
                        patching != null && patchingModel != null -> {
                            PatchingScreen(
                                patching,
                                patchingModel,
                                onBack = { back() },
                                openGameNative = gameNative?.openGameNative,
                                openLink = { url ->
                                    links.open(url)
                                    patchingModel.openedPage(url)
                                },
                                play = playUrl(patching.game.game).takeIf { canPlay }?.let { { links.open(it) } },
                                focusOnShow = mode.showsFocus,
                            )
                        }

                        matching != null -> {
                            MatchScreen(matching, state, matchActions, focusOnShow = mode.showsFocus)
                        }

                        else -> {
                            other()
                        }
                    }
                }

                if (wide) {
                    Row {
                        Sidebar(state, model::show)
                        Box(Modifier.weight(1f)) { matchOr(content) }
                        if (state.section == Section.LIBRARY && selected != null && state.matching == null &&
                            state.patching == null
                        ) {
                            Box(
                                Modifier.width(430.dp).fillMaxHeight().background(Palette.surface),
                            ) { details(selected) }
                        }
                    }
                } else {
                    Column {
                        TopBar(state, model::show)
                        matchOr(content)
                    }
                }
            }
            hintsFor(state, isSetup = gameNative != null && needsSetup(state)).ifEmpty { null }?.let { HintBar(it) }
        }
        links.qr?.let { QrDialog(it.url, it.message, links::closeQr) }
    }
}

private fun Section.title(state: AppState) =
    when (this) {
        Section.LIBRARY -> "Library" to state.library.size
        Section.UNIDENTIFIED -> "Unidentified" to state.unidentified.size + state.notChecked.size
        Section.SETTINGS -> "Settings" to null
    }

@Composable
private fun Sidebar(
    state: AppState,
    onShow: (Section) -> Unit,
) = Column(
    verticalArrangement = Arrangement.spacedBy(6.dp),
    modifier =
        Modifier
            .width(
                210.dp,
            ).fillMaxHeight()
            .background(Palette.surface)
            .padding(horizontal = 14.dp, vertical = 24.dp),
) {
    Text(
        APP_NAME,
        style = Type.heading,
        color = Palette.text,
        modifier = Modifier.padding(start = 14.dp, bottom = 16.dp),
    )
    Section.entries.forEach { SectionButton(it, state, onShow, Modifier.fillMaxWidth()) }
}

@Composable
private fun TopBar(
    state: AppState,
    onShow: (Section) -> Unit,
) = Row(
    horizontalArrangement = Arrangement.spacedBy(8.dp),
    verticalAlignment = Alignment.CenterVertically,
    modifier = Modifier.fillMaxWidth().background(Palette.surface).padding(horizontal = 24.dp, vertical = 8.dp),
) {
    Text(
        APP_NAME,
        style = Type.heading,
        color = Palette.text,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.weight(1f),
    )
    Section.entries.forEach { SectionButton(it, state, onShow) }
}

@Composable
private fun SectionButton(
    section: Section,
    state: AppState,
    onShow: (Section) -> Unit,
    modifier: Modifier = Modifier,
) {
    val (title, count) = section.title(state)
    val current = section == state.section
    Row(
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            modifier
                .heightIn(min = 44.dp)
                .widthIn(min = 44.dp)
                .clip(CornerShape)
                .background(if (current) Palette.raised else Palette.surface)
                .focusRing()
                .semantics { selected = current }
                .clickable(role = Role.Tab) { onShow(section) }
                .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Text(title, style = Type.strong, color = if (current) Palette.text else Palette.muted)
        count?.let {
            Text(
                "$it",
                style = Type.label,
                color = Palette.muted,
                modifier = Modifier.padding(start = 10.dp),
            )
        }
    }
}

/** Null for games that Steam does not know. */
private fun playUrl(game: InstalledGame) =
    game.storeId?.takeIf { game.store == Store.STEAM }?.let { "steam://rungameid/$it" }
