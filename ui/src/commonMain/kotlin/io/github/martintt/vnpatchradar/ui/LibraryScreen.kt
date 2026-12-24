package io.github.martintt.vnpatchradar.ui

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** How the library is searched and sorted. Kept while other screens are shown. */
@Stable
internal class LibraryView {
    var search by mutableStateOf("")
    var onlyYourLanguages by mutableStateOf(false)
    var sort by mutableStateOf(SortOrder.YOUR_LANGUAGES)
    var showsControls by mutableStateOf(false)
    val row = LazyListState()

    /** Set to put the focus on the selected game, or else the first one, as soon as it is shown. */
    var focusSelected by mutableStateOf(false)

    val isFiltered get() = search.isNotBlank() || onlyYourLanguages
}

/** Marks the games of the library for tests. */
const val GAME_TAG = "game"

/**
 * @property onOpen shows all patches of a game.
 * @property onSelect shows a game large, or opens it when it is already.
 * @property install null for a game whose patches cannot be installed from here.
 */
internal class LibraryActions(
    val onOpen: (String) -> Unit,
    val onSelect: (String) -> Unit,
    val onFocus: (String) -> Unit,
    val install: ((LibraryItem) -> Unit)?,
)

@Composable
internal fun LibraryScreen(
    state: AppState,
    view: LibraryView,
    items: List<LibraryItem>,
    selectedId: String?,
    actions: LibraryActions,
) {
    val messages = problemMessages(state)
    val selected = items.find { it.game.id == selectedId } ?: items.firstOrNull()
    if (view.focusSelected && selected != null) {
        LaunchedEffect(Unit) {
            // A game out of sight does not exist for the focus yet.
            val index = items.indexOf(selected)
            if (view.row.layoutInfo.visibleItemsInfo
                    .none { it.index == index }
            ) {
                view.row.scrollToItem(index)
            }
        }
    }
    Column(Modifier.fillMaxSize()) {
        if (view.showsControls) LibraryControls(state, view)
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.Bottom),
            modifier =
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = margin, vertical = 8.dp),
        ) {
            messages.forEach { message ->
                Column(Modifier.widthIn(max = 720.dp)) { Notice(message) }
            }
            if (selected == null) EmptyLibrary(state) else Hero(selected, state, view, actions)
        }
        LazyRow(
            state = view.row,
            contentPadding = PaddingValues(horizontal = margin, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(if (LocalRoomy.current) 18.dp else 14.dp),
            verticalAlignment = Alignment.Bottom,
            modifier = Modifier.fillMaxWidth(),
        ) {
            items(items, key = { it.game.id }) { item ->
                GameTile(
                    item,
                    state,
                    item == selected,
                    view,
                    takesFocus = view.focusSelected && item == selected,
                    onFocus = { actions.onFocus(item.game.id) },
                    onSelect = { actions.onSelect(item.game.id) },
                )
            }
        }
    }
}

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

@Composable
private fun GameTile(
    item: LibraryItem,
    state: AppState,
    selected: Boolean,
    view: LibraryView,
    takesFocus: Boolean,
    onFocus: () -> Unit,
    onSelect: () -> Unit,
) {
    val focus = remember { FocusRequester() }
    if (takesFocus) {
        LaunchedEffect(Unit) {
            focus.requestFocus()
            view.focusSelected = false
        }
    }
    var focused by remember { mutableStateOf(false) }
    val ring =
        when {
            focused && LocalInputMode.current.showsFocus -> Palette.accent
            selected -> Palette.text
            else -> Color.Transparent
        }
    val roomy = LocalRoomy.current
    val width by animateDpAsState(
        when {
            roomy -> if (selected) 136.dp else 116.dp
            else -> if (selected) 106.dp else 92.dp
        },
    )
    val shape = RoundedCornerShape(15.dp)
    Column(
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier =
            Modifier
                .width(width)
                .testTag(GAME_TAG)
                .onFocusChanged {
                    focused = it.isFocused
                    if (focused) onFocus()
                }.focusRequester(focus)
                .semantics { this.selected = selected }
                // The cover shows the focus.
                .clickable(interactionSource = null, indication = null, onClick = onSelect),
    ) {
        CoverImage(
            item.game.title,
            item.game.visualNovel.cover,
            state.settings.showAdult,
            Modifier
                .fillMaxWidth()
                .border(3.dp, ring, shape)
                .padding(5.dp)
                .aspectRatio(0.67f),
        )
        val isInstalled = state.installedIn(item.game).isNotEmpty()
        Row(Modifier.padding(horizontal = 5.dp)) {
            PatchStatus(tileStatus(item, state), isInstalled, tileColor(item), Type.label)
        }
    }
}

private fun tileColor(item: LibraryItem) =
    if (item.groups?.yourLanguages.isNullOrEmpty()) Palette.muted else Palette.text
