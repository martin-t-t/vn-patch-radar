package io.github.martintt.vnpatchradar.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import io.github.martintt.vnpatchradar.core.VisualNovel
import io.github.martintt.vnpatchradar.core.vndb.VisualNovelSearchResult
import io.github.martintt.vnpatchradar.core.vndb.VndbException

/** @property hide null for a game that is already matched. */
internal class MatchActions(
    val back: () -> Unit,
    val search: (String) -> Unit,
    val link: (VisualNovel) -> Unit,
    val hide: (() -> Unit)?,
    val unhide: () -> Unit,
)

/** Lets the user say which visual novel a game is. It never chooses by itself, as titles can mislead. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MatchScreen(
    matching: Matching,
    state: AppState,
    actions: MatchActions,
    focusOnShow: Boolean,
) {
    val game = matching.game
    var text by remember(game.key) { mutableStateOf(matching.searched) }
    val first = remember { FocusRequester() }
    LaunchedEffect(game.key) { if (focusOnShow) first.requestFocus() }
    val current = state.library.find { it.matchedByHand && it.game.key == game.key }?.visualNovel

    LazyColumn(
        contentPadding = PaddingValues(horizontal = margin, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item(key = "header") {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Heading("Which visual novel is this?")
                    Text("${game.title}, ${storeName(game.store)}", style = Type.body, color = Palette.muted)
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ActionButton("Back", actions.back, Modifier.focusRequester(first))
                    if (game in state.hidden) {
                        ActionButton("Stop hiding this game", actions.unhide)
                    } else {
                        actions.hide?.let { ActionButton("Not a visual novel", it) }
                    }
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    SearchField(text, { text = it }, "Title on VNDB", onSearch = { actions.search(text) })
                    ActionButton("Search VNDB", { actions.search(text) }, main = true)
                }
            }
        }
        messageFor(matching)?.let { item(key = "message") { Notice(it) } }
        items(matching.results.orEmpty(), key = { it.visualNovel.vndbId }) { result ->
            ResultRow(result, state, isCurrent = result.visualNovel.vndbId == current?.vndbId) {
                actions.link(result.visualNovel)
            }
        }
    }
}

private fun messageFor(matching: Matching): String? =
    when {
        matching.searching -> {
            "Searching VNDB."
        }

        matching.problem is VndbException.Unreachable -> {
            "VNDB could not be reached. Check your connection, then search again."
        }

        matching.problem is VndbException.Throttled -> {
            "VNDB is busy. Search again in a few minutes."
        }

        matching.problem != null -> {
            "The search did not work. Try again later."
        }

        matching.results?.isEmpty() == true -> {
            "Nothing found. Try a shorter title, without words such as “Edition”."
        }

        else -> {
            null
        }
    }

@Composable
private fun ResultRow(
    result: VisualNovelSearchResult,
    state: AppState,
    isCurrent: Boolean,
    onChoose: () -> Unit,
) = Row(
    horizontalArrangement = Arrangement.spacedBy(14.dp),
    verticalAlignment = Alignment.CenterVertically,
    modifier =
        Modifier
            .fillMaxWidth()
            .clip(CornerShape)
            .background(Palette.surface)
            .focusRing()
            .clickable(role = Role.Button, onClick = onChoose)
            .padding(10.dp),
) {
    val novel = result.visualNovel
    CoverImage("", novel.cover, state.settings.showAdult, Modifier.size(50.dp, 70.dp))
    Column(verticalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.weight(1f)) {
        Text(novel.title, style = Type.strong, color = Palette.text)
        result.originalTitle?.let { Text(it, style = Type.body, color = Palette.muted) }
        Text(result.year ?: "No release date", style = Type.label, color = Palette.muted)
    }
    if (isCurrent) Label("Your match", Palette.text)
}
