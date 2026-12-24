package io.github.martintt.vnpatchradar.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.martintt.vnpatchradar.core.InstalledGame
import io.github.martintt.vnpatchradar.core.Store

/** Where the user is in the list. Kept while other screens are shown. */
@Stable
internal class UnidentifiedView {
    val list = LazyListState()
    var showHidden by mutableStateOf(false)

    /** The game that was opened last, and the one to go on with once that is dealt with. */
    var opened: String? = null
        private set
    var following: String? = null
        private set

    /** Set to the key of a game to put the focus on it as soon as it is shown. */
    var toFocus by mutableStateOf<String?>(null)

    fun onOpen(
        game: InstalledGame,
        shown: List<InstalledGame>,
    ) {
        val index = shown.indexOf(game)
        opened = game.key
        following = (shown.getOrNull(index + 1) ?: shown.getOrNull(index - 1))?.key
    }
}

private sealed interface Entry {
    val key: String

    data class Title(
        val title: String,
        val text: String,
    ) : Entry {
        override val key get() = "title $title"
    }

    data class Game(
        val game: InstalledGame,
    ) : Entry {
        override val key get() = game.key
    }

    data class HiddenToggle(
        val count: Int,
    ) : Entry {
        override val key get() = "hidden toggle"
    }
}

private fun entries(
    state: AppState,
    showHidden: Boolean,
): List<Entry> {
    val (steam, others) = state.unidentified.partition { it.store == Store.STEAM }

    fun group(
        title: String,
        text: String,
        games: List<InstalledGame>,
    ) = if (games.isEmpty()) {
        emptyList()
    } else {
        listOf(Entry.Title("$title (${games.size})", text)) +
            games.map(Entry::Game)
    }

    return group(
        "Not checked yet",
        "VNDB could not be asked about these games. Scan again to check them.",
        state.notChecked,
    ) +
        group(
            "From other sources",
            "Only games from Steam can be recognised. Choose a game to find it on VNDB yourself.",
            others,
        ) +
        group(
            "Not known to VNDB",
            "Most of these are simply not visual novels. If one is, choose it to find it on VNDB yourself.",
            steam,
        ) +
        listOfNotNull(Entry.HiddenToggle(state.hidden.size).takeIf { state.hidden.isNotEmpty() }) +
        if (showHidden) state.hidden.map(Entry::Game) else emptyList()
}

/** The key of the first game in the list. */
internal fun firstUnidentified(state: AppState): String? =
    entries(state, showHidden = false).firstOrNull { it is Entry.Game }?.key

@Composable
internal fun UnidentifiedScreen(
    state: AppState,
    view: UnidentifiedView,
    onOpen: (InstalledGame) -> Unit,
) {
    val entries = entries(state, view.showHidden)
    if (entries.isEmpty()) {
        EmptyMessage(
            if (state.scanning) "Looking for your games" else "Nothing here",
            if (state.scanning) "This takes a few seconds." else "All installed games are visual novels.",
        )
        return
    }
    view.toFocus?.let { key ->
        LaunchedEffect(key) {
            // A game out of sight does not exist for the focus yet.
            val index = entries.indexOfFirst { it.key == key }
            if (index < 0) {
                view.toFocus = null
            } else if (view.list.layoutInfo.visibleItemsInfo
                    .none { it.index == index }
            ) {
                view.list.scrollToItem(index)
            }
        }
    }
    LazyColumn(
        state = view.list,
        contentPadding = PaddingValues(horizontal = margin, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        items(entries, key = { it.key }) { entry ->
            when (entry) {
                is Entry.Title -> {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(bottom = 8.dp),
                    ) {
                        Heading(entry.title)
                        Text(entry.text, style = Type.body, color = Palette.muted)
                    }
                }

                is Entry.Game -> {
                    GameRow(entry.game, view, isHidden = entry.game in state.hidden) {
                        view.onOpen(entry.game, entries.filterIsInstance<Entry.Game>().map { it.game })
                        onOpen(entry.game)
                    }
                }

                is Entry.HiddenToggle -> {
                    ActionButton(
                        "${if (view.showHidden) "Close" else "Show"} hidden games (${entry.count})",
                        onClick = { view.showHidden = !view.showHidden },
                    )
                }
            }
        }
    }
}

@Composable
private fun GameRow(
    game: InstalledGame,
    view: UnidentifiedView,
    isHidden: Boolean,
    onOpen: () -> Unit,
) {
    val focus = remember { FocusRequester() }
    if (view.toFocus == game.key) {
        LaunchedEffect(Unit) {
            focus.requestFocus()
            view.toFocus = null
        }
    }
    Row(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 44.dp)
                .clip(CornerShape)
                .background(Palette.surface)
                .focusRing()
                .focusRequester(focus)
                .clickable(role = Role.Button, onClick = onOpen)
                .padding(horizontal = 16.dp, vertical = 11.dp),
    ) {
        Text(
            game.title,
            style = Type.strong,
            color = if (isHidden) Palette.muted else Palette.text,
            modifier = Modifier.weight(1f),
        )
        if (game.store != Store.STEAM) Text(storeName(game.store), style = Type.label, color = Palette.muted)
    }
}
