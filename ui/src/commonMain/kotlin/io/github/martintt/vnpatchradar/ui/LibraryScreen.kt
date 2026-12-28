package io.github.martintt.vnpatchradar.ui

import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.martintt.vnpatchradar.core.Cover
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.exp

/** How the library is searched and sorted. Kept while other screens are shown. */
@Stable
internal class LibraryView {
    var search by mutableStateOf("")
    var onlyYourLanguages by mutableStateOf(false)
    var sort by mutableStateOf(SortOrder.YOUR_LANGUAGES)
    var showsControls by mutableStateOf(false)
    val row = LazyListState()
    val grid = LazyGridState()

    /** Set to put the focus on the selected game, or else the first one, as soon as it is shown. */
    var focusSelected by mutableStateOf(false)

    val isFiltered get() = search.isNotBlank() || onlyYourLanguages
}

/** Marks the games of the library for tests. */
const val GAME_TAG = "game"

/**
 * @property onOpen shows all patches of a game.
 * @property onSelect shows a game large, or opens it when it is already.
 * @property onMove shows another game large.
 * @property install null for a game whose patches cannot be installed from here.
 */
internal class LibraryActions(
    val onOpen: (String) -> Unit,
    val onSelect: (String) -> Unit,
    val onFocus: (String) -> Unit,
    val onMove: (String) -> Unit,
    val install: ((LibraryItem) -> Unit)?,
)

/** @param marksSelected whether the selected game is marked when all games are shown at once. */
@Composable
internal fun LibraryScreen(
    state: AppState,
    view: LibraryView,
    items: List<LibraryItem>,
    selectedId: String?,
    marksSelected: Boolean,
    actions: LibraryActions,
) {
    val selected = items.find { it.game.id == selectedId } ?: items.firstOrNull()
    Column(Modifier.fillMaxSize()) {
        if (view.showsControls) LibraryControls(state, view)
        if (state.settings.libraryGrid) {
            GameGrid(state, view, items, selected, marksSelected, actions)
        } else {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.Bottom),
                modifier =
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = margin, vertical = 8.dp),
            ) {
                Problems(state)
                if (selected == null) EmptyLibrary(state) else Hero(selected, state, view, actions)
            }
            GameRow(state, view, items, selected, actions)
        }
    }
}

@Composable
private fun Problems(state: AppState) =
    problemMessages(state).forEach { message ->
        Column(Modifier.widthIn(max = 720.dp)) { Notice(message) }
    }

/** All games at once. */
@Composable
private fun GameGrid(
    state: AppState,
    view: LibraryView,
    items: List<LibraryItem>,
    selected: LibraryItem?,
    marksSelected: Boolean,
    actions: LibraryActions,
) {
    if (view.focusSelected && selected != null) {
        LaunchedEffect(Unit) {
            // A game out of sight does not exist for the focus yet.
            val isVisible =
                view.grid.layoutInfo.visibleItemsInfo
                    .any { it.key == selected.game.id }
            // The first item is the header.
            if (!isVisible) view.grid.scrollToItem(items.indexOf(selected) + 1)
        }
    }
    val roomy = LocalRoomy.current
    LazyVerticalGrid(
        columns = GridCells.Adaptive(if (roomy) 136.dp else 106.dp),
        state = view.grid,
        contentPadding = PaddingValues(start = margin, end = margin, top = 4.dp, bottom = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(if (roomy) 18.dp else 14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item(key = "header", span = { GridItemSpan(maxLineSpan) }) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Problems(state)
                if (items.isEmpty()) {
                    EmptyLibrary(state)
                } else {
                    Heading(if (items.size == 1) "1 visual novel" else "${items.size} visual novels")
                }
            }
        }
        items(items, key = { it.game.id }) { item ->
            Tile(
                item,
                state,
                view,
                isSelected = item === selected,
                isMarked = marksSelected && item === selected,
                actions,
                showsTitle = true,
                Modifier.fillMaxWidth(),
            )
        }
    }
}

/** The games next to each other, with arrows for the mouse. */
@Composable
private fun GameRow(
    state: AppState,
    view: LibraryView,
    items: List<LibraryItem>,
    selected: LibraryItem?,
    actions: LibraryActions,
) {
    val index = items.indexOfFirst { it === selected }
    val usesPointer = !LocalInputMode.current.showsFocus
    if (view.focusSelected && selected != null) {
        LaunchedEffect(Unit) {
            // A game out of sight does not exist for the focus yet.
            if (view.row.layoutInfo.visibleItemsInfo
                    .none { it.index == index }
            ) {
                view.row.scrollToItem(index)
            }
        }
    }
    // The focus of the keys already takes the row with it.
    LaunchedEffect(selected?.game?.id) { if (usesPointer && index >= 0) view.row.reveal(index) }
    val roomy = LocalRoomy.current
    Box {
        LazyRow(
            state = view.row,
            contentPadding = PaddingValues(horizontal = margin, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(if (roomy) 18.dp else 14.dp),
            verticalAlignment = Alignment.Top,
            modifier = Modifier.fillMaxWidth().scrolledByWheel(view.row),
        ) {
            items(items, key = { it.game.id }) { item ->
                val isSelected = item === selected
                Tile(
                    item,
                    state,
                    view,
                    isSelected,
                    isMarked = isSelected,
                    actions,
                    showsTitle = false,
                    Modifier.width(if (roomy) 124.dp else 98.dp),
                )
            }
        }
        if (usesPointer) {
            items.getOrNull(index - 1)?.let {
                Arrow(Icons.back, "Previous game", Alignment.CenterStart) { actions.onMove(it.game.id) }
            }
            items.getOrNull(index + 1)?.takeIf { index >= 0 }?.let {
                Arrow(Icons.next, "Next game", Alignment.CenterEnd) { actions.onMove(it.game.id) }
            }
        }
    }
}

@Composable
private fun BoxScope.Arrow(
    icon: ImageVector,
    description: String,
    side: Alignment,
    onClick: () -> Unit,
) = IconButton(
    icon,
    description,
    onClick,
    // The arrow keys go from game to game themselves.
    Modifier.align(side).focusProperties { canFocus = false }.border(2.dp, Palette.muted, PillShape),
)

/** Scrolls no further than needed to show the whole item. */
private suspend fun LazyListState.reveal(index: Int) {
    val item = layoutInfo.visibleItemsInfo.find { it.index == index } ?: return animateScrollToItem(index)
    val end = layoutInfo.viewportEndOffset - layoutInfo.afterContentPadding
    val missing = item.offset + item.size - end
    when {
        item.offset < 0 -> animateScrollBy(item.offset.toFloat(), tween(REVEAL_MS))
        missing > 0 -> animateScrollBy(missing.toFloat(), tween(REVEAL_MS))
    }
}

/** Without this, a mouse wheel only scrolls a row while Shift is held. */
private fun Modifier.scrolledByWheel(row: LazyListState) =
    pointerInput(row) {
        coroutineScope {
            val steps = Channel<Float>(Channel.UNLIMITED)
            launch { row.glide(steps) }
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent()
                    if (event.type != PointerEventType.Scroll) continue
                    val change = event.changes.first()
                    if (change.isConsumed || change.scrollDelta.y == 0f) continue
                    steps.trySend(change.scrollDelta.y * WHEEL_STEP.toPx())
                    change.consume()
                }
            }
        }
    }

/** Spreads the [steps] of a mouse wheel over a few frames, as they would look like jumps. */
private suspend fun LazyListState.glide(steps: Channel<Float>) {
    for (step in steps) {
        var left = step
        scroll {
            var last = withFrameNanos { it }
            while (abs(left) > 0.5f) {
                val now = withFrameNanos { it }
                while (true) left += steps.tryReceive().getOrNull() ?: break
                val part = left * (1 - exp((last - now) / GLIDE_NANOS))
                last = now
                left -= part
                // At the end of the row, the rest leads nowhere.
                if (part != 0f && scrollBy(part) == 0f) left = 0f
            }
        }
    }
}

private const val REVEAL_MS = 120
private const val GLIDE_NANOS = 35_000_000f

private val WHEEL_STEP = 64.dp

/** The selected game, with the one thing that most people want to do with it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Hero(
    item: LibraryItem,
    state: AppState,
    view: LibraryView,
    actions: LibraryActions,
) = Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.widthIn(max = 820.dp)) {
    val title = item.game.title
    Text(
        title,
        style =
            when {
                title.length > LONG_TITLE -> Type.title
                LocalRoomy.current -> Type.hero
                else -> Type.smallHero
            },
        color = Palette.text,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.semantics { heading() },
    )
    Text(heroText(item, state), style = Type.heading.copy(fontWeight = Type.body.fontWeight), color = Palette.text)
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier =
            Modifier.padding(top = 6.dp).onPreviewKeyEvent {
                // The nearest game below is often another one than the selected one.
                val isDown = it.key == Key.DirectionDown && it.type == KeyEventType.KeyDown
                if (isDown) view.focusSelected = true
                isDown
            },
    ) {
        val install = actions.install?.takeIf { patchToInstall(item, state) != null }
        install?.let {
            ActionButton("Install in ${state.settings.languagesLabel()}", { it(item) }, main = true)
        }
        val count = item.groups?.count ?: 0
        ActionButton(
            if (count > 1) "All $count patches" else "Details",
            { actions.onOpen(item.game.id) },
            main = install == null,
            overArt = true,
        )
    }
}

/** From this length on, the title of a game does not fit in large letters. */
private const val LONG_TITLE = 30

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LibraryControls(
    state: AppState,
    view: LibraryView,
) = FlowRow(
    horizontalArrangement = Arrangement.spacedBy(12.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp),
    itemVerticalAlignment = Alignment.CenterVertically,
    modifier = Modifier.fillMaxWidth().padding(horizontal = margin, vertical = 4.dp),
) {
    SearchField(view.search, { view.search = it }, "Search your games")
    ActionButton(
        if (view.onlyYourLanguages) "Show: ${state.settings.languagesLabel()} only" else "Show: all games",
        onClick = { view.onlyYourLanguages = !view.onlyYourLanguages },
        overArt = true,
    )
    ActionButton(
        "Sort: ${view.sort.label.lowercase()}",
        onClick = { view.sort = SortOrder.entries[(view.sort.ordinal + 1) % SortOrder.entries.size] },
        overArt = true,
    )
}

@Composable
private fun EmptyLibrary(state: AppState) =
    when {
        state.scanning && state.library.isEmpty() -> {
            LibraryMessage("Looking for your visual novels", "This takes a few seconds the first time.")
        }

        state.library.isNotEmpty() -> {
            LibraryMessage("No match", "No visual novel fits your search and filter.")
        }

        state.notChecked.isNotEmpty() -> {
            LibraryMessage(
                "Your games are not checked yet",
                "${state.notChecked.size} installed games were found, but VNDB could not tell which are visual novels.",
            )
        }

        state.unidentified.isNotEmpty() -> {
            LibraryMessage(
                "No visual novels found",
                "VNDB knows none of your ${state.unidentified.size} installed games. They are under Unidentified.",
            )
        }

        else -> {
            LibraryMessage("No games found", "Install a visual novel, then scan again.")
        }
    }

/** Where the title of a game is otherwise. */
@Composable
private fun LibraryMessage(
    title: String,
    text: String,
) = Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.widthIn(max = 720.dp)) {
    Text(title, style = Type.title, color = Palette.text, modifier = Modifier.semantics { heading() })
    Text(text, style = Type.body, color = Palette.muted)
}

/** Reads what a cover needs, so that [GameTile] is only drawn again when that changes. */
@Composable
private fun Tile(
    item: LibraryItem,
    state: AppState,
    view: LibraryView,
    isSelected: Boolean,
    isMarked: Boolean,
    actions: LibraryActions,
    showsTitle: Boolean,
    modifier: Modifier,
) {
    val current by rememberUpdatedState(actions)
    val id = item.game.id
    GameTile(
        item.game.title,
        item.game.visualNovel.cover,
        state.settings.showAdult,
        tileStatus(item, state),
        isInstalled = state.installedIn(item.game).isNotEmpty(),
        hasYours = !item.groups?.yourLanguages.isNullOrEmpty(),
        isMarked,
        view,
        takesFocus = view.focusSelected && isSelected,
        onFocus = remember(id) { { current.onFocus(id) } },
        onSelect = remember(id) { { current.onSelect(id) } },
        showsTitle,
        modifier,
    )
}

@Composable
private fun GameTile(
    title: String,
    cover: Cover?,
    showAdult: Boolean,
    status: String,
    isInstalled: Boolean,
    hasYours: Boolean,
    isMarked: Boolean,
    view: LibraryView,
    takesFocus: Boolean,
    onFocus: () -> Unit,
    onSelect: () -> Unit,
    showsTitle: Boolean,
    modifier: Modifier,
) {
    val focus = remember { FocusRequester() }
    if (takesFocus) {
        LaunchedEffect(Unit) {
            focus.requestFocus()
            view.focusSelected = false
        }
    }
    var focused by remember { mutableStateOf(false) }
    val interactions = remember { MutableInteractionSource() }
    val isHovered by interactions.collectIsHoveredAsState()
    val ring =
        when {
            focused && LocalInputMode.current.showsFocus -> Palette.accent
            isMarked -> Palette.text
            isHovered -> Palette.muted
            else -> Color.Transparent
        }
    Column(
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier =
            modifier
                .testTag(GAME_TAG)
                .onFocusChanged {
                    focused = it.isFocused
                    if (focused) onFocus()
                }.focusRequester(focus)
                .semantics { selected = isMarked }
                // The cover shows the focus.
                .clickable(interactions, indication = null, onClick = onSelect),
    ) {
        CoverImage(
            title,
            cover,
            showAdult,
            Modifier
                .fillMaxWidth()
                .border(3.dp, ring, RoundedCornerShape(15.dp))
                .padding(5.dp)
                .aspectRatio(0.67f),
        )
        Column(Modifier.padding(horizontal = 5.dp)) {
            if (showsTitle) {
                Text(
                    title,
                    style = Type.label,
                    color = Palette.text,
                    // The chapters of a series only differ at the end.
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            PatchStatus(status, isInstalled, if (hasYours) Palette.text else Palette.muted, Type.label)
        }
    }
}
