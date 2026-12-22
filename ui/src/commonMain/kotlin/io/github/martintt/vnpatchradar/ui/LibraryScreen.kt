package io.github.martintt.vnpatchradar.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.martintt.vnpatchradar.core.InstalledGame
import io.github.martintt.vnpatchradar.core.Store

/** How the library is searched and sorted. Kept while other screens are shown. */
@Stable
internal class LibraryView {
    var search by mutableStateOf("")
    var onlyYourLanguages by mutableStateOf(false)
    var sort by mutableStateOf(SortOrder.YOUR_LANGUAGES)
    val grid = LazyGridState()

    /** Set to put the focus on the selected game, or else the first one, as soon as it is shown. */
    var focusSelected by mutableStateOf(false)
}

@Composable
internal fun LibraryScreen(
    state: AppState,
    view: LibraryView,
    items: List<LibraryItem>,
    selectedId: String?,
    onOpen: (String) -> Unit,
    onScan: () -> Unit,
) {
    val messages = problemMessages(state)
    val toFocus = items.find { it.game.id == selectedId } ?: items.firstOrNull()
    if (view.focusSelected && toFocus != null) {
        LaunchedEffect(Unit) {
            // A game out of sight does not exist for the focus yet. The controls and messages come first.
            val index = 1 + messages.size + items.indexOf(toFocus)
            if (view.grid.layoutInfo.visibleItemsInfo
                    .none { it.index == index }
            ) {
                view.grid.scrollToItem(index)
            }
        }
    }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 132.dp),
        state = view.grid,
        contentPadding = PaddingValues(24.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        val wholeRow: LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }
        item(key = "controls", span = wholeRow) { LibraryControls(state, view, onScan) }
        items(messages, key = { it }, span = { GridItemSpan(maxLineSpan) }) { Notice(it) }
        if (items.isEmpty()) {
            item(key = "empty", span = wholeRow) { EmptyLibrary(state) }
        }
        items(items, key = { it.game.id }) { item ->
            GameTile(
                item,
                state,
                item.game.id == selectedId,
                view,
                takesFocus = view.focusSelected && item == toFocus,
            ) {
                onOpen(item.game.id)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LibraryControls(
    state: AppState,
    view: LibraryView,
    onScan: () -> Unit,
) = FlowRow(
    horizontalArrangement = Arrangement.spacedBy(12.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
    itemVerticalAlignment = Alignment.CenterVertically,
    modifier = Modifier.fillMaxWidth(),
) {
    val focus = LocalFocusManager.current
    OutlinedTextField(
        value = view.search,
        onValueChange = { view.search = it },
        singleLine = true,
        textStyle = Type.body,
        placeholder = { Text("Search your games", style = Type.body, color = Palette.muted) },
        modifier =
            Modifier
                .widthIn(max = 280.dp)
                .focusRing()
                // Otherwise the text field keeps these keys, and the focus with them.
                .onPreviewKeyEvent { event ->
                    val direction = event.key.direction.takeIf { it == FocusDirection.Up || it == FocusDirection.Down }
                    direction != null && event.type == KeyEventType.KeyDown && focus.moveFocus(direction)
                },
    )
    ActionButton(
        if (view.onlyYourLanguages) "Show: ${state.settings.languagesLabel()} only" else "Show: all games",
        onClick = { view.onlyYourLanguages = !view.onlyYourLanguages },
    )
    ActionButton(
        "Sort: ${view.sort.label.lowercase()}",
        onClick = { view.sort = SortOrder.entries[(view.sort.ordinal + 1) % SortOrder.entries.size] },
    )
    ActionButton(if (state.scanning) "Scanning" else "Scan again", onScan, enabled = !state.scanning)
}

@Composable
private fun EmptyLibrary(state: AppState) =
    when {
        state.scanning && state.library.isEmpty() -> {
            EmptyMessage("Looking for your visual novels", "This takes a few seconds the first time.")
        }

        state.library.isNotEmpty() -> {
            EmptyMessage("No match", "No visual novel fits your search and filter.")
        }

        state.notChecked.isNotEmpty() -> {
            EmptyMessage(
                "Your games are not checked yet",
                "${state.notChecked.size} installed games were found, but VNDB could not tell which are visual novels.",
            )
        }

        state.unidentified.isNotEmpty() -> {
            EmptyMessage(
                "No visual novels found",
                "VNDB knows none of your ${state.unidentified.size} installed games. They are under Unidentified.",
            )
        }

        else -> {
            EmptyMessage("No games found", "Install a visual novel, then scan again.")
        }
    }

@Composable
private fun GameTile(
    item: LibraryItem,
    state: AppState,
    selected: Boolean,
    view: LibraryView,
    takesFocus: Boolean,
    onOpen: () -> Unit,
) {
    val focus = remember { FocusRequester() }
    if (takesFocus) {
        LaunchedEffect(Unit) {
            focus.requestFocus()
            view.focusSelected = false
        }
    }
    Column(
        verticalArrangement = Arrangement.spacedBy(2.dp),
        modifier =
            Modifier
                .clip(CornerShape)
                .then(if (selected) Modifier.border(2.dp, Palette.muted, CornerShape) else Modifier)
                .focusRing()
                .focusRequester(focus)
                .semantics { this.selected = selected }
                .clickable(onClick = onOpen)
                .padding(7.dp),
    ) {
        CoverImage(
            item.game.title,
            item.game.visualNovel.cover,
            state.settings.showAdult,
            Modifier.fillMaxWidth().aspectRatio(0.7f),
        )
        Text(
            item.game.title,
            style = Type.strong,
            color = Palette.text,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 6.dp),
        )
        val groups = item.groups
        if (groups == null) {
            Text(
                if (state.scanning) "Looking for patches" else "Not checked yet",
                style = Type.label,
                color = Palette.muted,
            )
        } else {
            val yours = groups.yourLanguages.size
            Text(
                yourLanguagesCount(yours, state.settings),
                style = Type.label,
                color = if (yours > 0) Palette.language else Palette.muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text("${patchCount(groups.count)} in all", style = Type.label, color = Palette.muted)
        }
    }
}

@Composable
internal fun UnidentifiedScreen(state: AppState) {
    if (state.unidentified.isEmpty() && state.notChecked.isEmpty()) {
        EmptyMessage(
            if (state.scanning) "Looking for your games" else "Nothing here",
            if (state.scanning) "This takes a few seconds." else "All installed games are visual novels.",
        )
        return
    }
    LazyColumn(
        contentPadding = PaddingValues(24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        gameList(
            "Not checked yet",
            "VNDB could not be asked about these games. Scan again to check them.",
            state.notChecked,
        )
        gameList(
            "Not known to VNDB",
            "Most of these are simply not visual novels. If one is, VNDB has no link to its store page yet.",
            state.unidentified.filter { it.store == Store.STEAM },
        )
        gameList(
            "From other stores",
            "Only games from Steam can be looked up for now.",
            state.unidentified.filter { it.store != Store.STEAM },
        )
    }
}

private fun LazyListScope.gameList(
    title: String,
    text: String,
    games: List<InstalledGame>,
) {
    if (games.isEmpty()) return
    item {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(bottom = 8.dp)) {
            Heading("$title (${games.size})")
            Text(text, style = Type.body, color = Palette.muted)
        }
    }
    items(games) { game ->
        // Focusable, so that the list can be scrolled without a mouse.
        Text(
            game.title,
            style = Type.strong,
            color = Palette.text,
            modifier = Modifier.fillMaxWidth().listRow(),
        )
    }
}
