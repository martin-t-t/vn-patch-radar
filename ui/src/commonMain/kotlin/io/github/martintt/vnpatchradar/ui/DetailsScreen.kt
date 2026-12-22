package io.github.martintt.vnpatchradar.ui

import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyListScope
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.martintt.vnpatchradar.core.Completeness
import io.github.martintt.vnpatchradar.core.EditionMatch
import io.github.martintt.vnpatchradar.core.InstalledGame
import io.github.martintt.vnpatchradar.core.Patch
import io.github.martintt.vnpatchradar.core.PatchLink
import io.github.martintt.vnpatchradar.core.PatchType
import io.github.martintt.vnpatchradar.core.Store
import io.github.martintt.vnpatchradar.core.TypeBasis
import io.github.martintt.vnpatchradar.core.settings.Settings
import kotlin.time.Clock

/**
 * @property openLink opens a page in the browser.
 * @property install starts installing a patch, or one that is not listed. Null where that is not possible.
 * @property changeMatch and [removeMatch] are for games that the user matched.
 */
internal class DetailsActions(
    val openLink: (String) -> Unit,
    val showQr: (String) -> Unit,
    val back: (() -> Unit)?,
    val changeMatch: (InstalledGame) -> Unit,
    val removeMatch: (InstalledGame) -> Unit,
    val install: ((Patch?) -> Unit)? = null,
    val undo: (InstalledPatchInfo) -> Unit = {},
)

/** @param focusOnShow moves the focus here, after which [onFocused] is called. */
@Composable
internal fun DetailsScreen(
    game: LibraryGame,
    state: AppState,
    today: String,
    actions: DetailsActions,
    focusOnShow: Boolean,
    onFocused: () -> Unit,
) {
    val first = remember { FocusRequester() }
    if (focusOnShow) {
        LaunchedEffect(game.id) {
            first.requestFocus()
            onFocused()
        }
    }
    var showOtherLanguages by remember(game.id) { mutableStateOf(false) }
    val settings = state.settings
    val groups = game.patches?.let { groupPatches(it, settings) }
    val installed = state.installed.filter { it.gameKey == game.game.key }
    val installedIds = installed.map { it.patchId }.toSet()

    LazyColumn(
        contentPadding = PaddingValues(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item(key = "header") { Header(game, settings, actions, Modifier.focusRequester(first)) }
        if (installed.isNotEmpty()) {
            item(key = "installed") { Heading("Installed (${installed.size})", Modifier.padding(top = 6.dp)) }
            items(installed, key = { "installed ${it.id}" }) { InstalledCard(it, actions) }
        }
        if (groups == null) {
            item(key = "unknown") {
                Notice(
                    if (state.scanning) {
                        "Looking for patches."
                    } else {
                        "The patches of this game are not known yet, because VNDB could not be asked. Scan again to try."
                    },
                )
            }
            return@LazyColumn
        }
        if (game.matchedByHand && game.releases.isEmpty() && groups.count > 0) {
            item(key = "uncertain") {
                Notice("It is not known which edition you have, so check that a patch fits before you use it.")
            }
        }
        if (groups.count == 0) item(key = "none") { Notice("VNDB lists no patches to show for this game.") }

        val label = settings.languagesLabel().replaceFirstChar { it.uppercase() }
        patchGroup(label, Palette.language, groups.yourLanguages, installedIds, today, actions)
        if (groups.yourLanguages.isEmpty() && groups.count > 0 && settings.languages.isNotEmpty()) {
            item(key = "none yours") {
                Text("No patch in ${settings.languagesLabel()}.", style = Type.body, color = Palette.muted)
            }
        }
        patchGroup("Restoration / 18+", Palette.restoration, groups.restoration, installedIds, today, actions)
        patchGroup("Fixes and extras", Palette.other, groups.other, installedIds, today, actions)
        hiddenMessage(groups)?.let { item(key = "hidden") { Notice(it) } }
        if (groups.otherLanguages.isNotEmpty()) {
            item(key = "other languages") {
                val count = patchCount(groups.otherLanguages.size)
                ActionButton(
                    if (showOtherLanguages) "Hide other languages" else "Show $count in other languages",
                    onClick = { showOtherLanguages = !showOtherLanguages },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (showOtherLanguages) {
                patchGroup("Other languages", Palette.muted, groups.otherLanguages, installedIds, today, actions)
            }
        }
    }
}

private fun hiddenMessage(groups: PatchGroups): String? {
    val hidden =
        listOfNotNull(
            groups.hiddenAdult.takeIf { it > 0 }?.let { "${patchCount(it)} with adult content" },
            groups.hiddenMachineTranslations.takeIf { it > 0 }?.let { count ->
                if (count == 1) "1 machine translation" else "$count machine translations"
            },
        )
    return if (hidden.isEmpty()) null else "Hidden: ${hidden.joinToString(" and ")}. You can change this in Settings."
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Header(
    game: LibraryGame,
    settings: Settings,
    actions: DetailsActions,
    first: Modifier,
) = Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        CoverImage(game.title, game.visualNovel.cover, settings.showAdult, Modifier.size(76.dp, 108.dp))
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Heading(game.title)
            if (game.matchedByHand) {
                Text("Matched by you to ${game.visualNovel.title}", style = Type.body, color = Palette.muted)
            }
            val languages =
                game.releases
                    .flatMap { it.languages }
                    .distinct()
                    .map(::languageName)
                    .sorted()
            Text(
                listOf(storeName(game.game.store), "in ${languages.joinToString()}".takeIf { languages.isNotEmpty() })
                    .filterNotNull()
                    .joinToString(", "),
                style = Type.body,
                color = Palette.muted,
            )
        }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        actions.back?.let { ActionButton("Back to library", it, first) }
        ActionButton(
            "Game on VNDB",
            { actions.openLink("https://vndb.org/${game.visualNovel.vndbId}") },
            if (actions.back == null) first else Modifier,
        )
        actions.install?.let { ActionButton("Install another patch", { it(null) }) }
        if (game.matchedByHand) {
            ActionButton("Change match", { actions.changeMatch(game.game) })
            ActionButton("Remove match", { actions.removeMatch(game.game) })
        }
    }
}

internal fun storeName(store: Store) =
    when (store) {
        Store.STEAM -> "Steam"
        Store.GOG -> "GOG"
        Store.EPIC -> "Epic Games"
        Store.AMAZON -> "Amazon"
        Store.OTHER -> "Not from a store"
    }

private fun LazyListScope.patchGroup(
    title: String,
    color: Color,
    patches: List<Patch>,
    installed: Set<String>,
    today: String,
    actions: DetailsActions,
) {
    if (patches.isEmpty()) return
    item(key = title) { Heading("$title (${patches.size})", Modifier.padding(top = 6.dp), color) }
    items(patches, key = { "${it.source} ${it.id}" }) { PatchCard(it, it.id in installed, today, actions) }
}

@Composable
private fun InstalledCard(
    patch: InstalledPatchInfo,
    actions: DetailsActions,
) = Column(
    verticalArrangement = Arrangement.spacedBy(8.dp),
    modifier = Modifier.fillMaxWidth().background(Palette.raised, CornerShape).padding(14.dp),
) {
    Text(patch.title, style = Type.strong, color = Palette.text)
    if (patch.halfUndone) {
        Text(
            "Undoing it did not finish. Close the game, then undo it again.",
            style = Type.body,
            color = Palette.accent,
        )
    }
    ActionButton("Undo patch", { actions.undo(patch) })
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PatchCard(
    patch: Patch,
    isInstalled: Boolean,
    today: String,
    actions: DetailsActions,
) = Column(
    verticalArrangement = Arrangement.spacedBy(8.dp),
    modifier = Modifier.fillMaxWidth().background(Palette.raised, CornerShape).padding(14.dp),
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (isInstalled) Label("Installed", Palette.accent, filled = true)
        when (patch.editionMatch) {
            EditionMatch.FOR_INSTALLED -> Label("For your version", Palette.text, filled = true)
            EditionMatch.MENTIONS_INSTALLED -> Label("Mentions your version", Palette.text)
            EditionMatch.UNKNOWN -> Label("Edition unknown", Palette.muted)
        }
        patch.languages.forEach { Label(languageName(it), Palette.language) }
        if (!patch.isOut(today)) Label("Not out yet", Palette.accent)
        if (patch.completeness == Completeness.PARTIAL) Label("Partial", Palette.accent)
        if (patch.completeness == Completeness.TRIAL) Label("Trial", Palette.accent)
        if (patch.machineTranslated) Label("Machine translated", Palette.accent)
        if (patch.adult) Label("18+", Palette.restoration)
        Label(if (patch.official) "Official" else "Fan-made", Palette.muted)
    }
    Text(patch.title, style = Type.strong, color = Palette.text)
    Text(listOf(dateText(patch), typeText(patch)).joinToString(". ") + ".", style = Type.body, color = Palette.muted)
    patch.notes?.let { Notes(it) }
    PatchLinks(patch.links.filter { it.url.startsWith("https://") || it.url.startsWith("http://") }, actions)
    actions.install?.let { ActionButton("Install from a file", { it(patch) }) }
}

/** The date in the form that VNDB uses, such as 2026-01-31. */
internal fun today() =
    Clock.System
        .now()
        .toString()
        .take(10)

private fun dateText(patch: Patch) = patch.released?.let(::readableDate) ?: "No release date"

private fun typeText(patch: Patch): String {
    val type =
        when (patch.type) {
            PatchType.LANGUAGE -> "translation"
            PatchType.RESTORATION -> "restoration"
            PatchType.OTHER -> "fix or extra"
        }
    return when (patch.typeBasis) {
        TypeBasis.STATED -> type.replaceFirstChar { it.uppercase() }
        TypeBasis.INFERRED -> "Probably a $type"
        TypeBasis.GUESSED -> "Possibly a $type"
    }
}

@Composable
private fun Notes(notes: String) {
    var expanded by remember { mutableStateOf(false) }
    var isCut by remember { mutableStateOf(false) }
    Text(
        notes,
        style = Type.body,
        color = Palette.text,
        maxLines = if (expanded) Int.MAX_VALUE else 3,
        overflow = TextOverflow.Ellipsis,
        onTextLayout = { if (!expanded) isCut = it.hasVisualOverflow },
    )
    if (isCut) ActionButton(if (expanded) "Show less" else "Show all notes", { expanded = !expanded })
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PatchLinks(
    links: List<PatchLink>,
    actions: DetailsActions,
) = FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
    // The source's own page always comes last.
    val pages = links.dropLast(1)
    pages.forEachIndexed { index, link ->
        val name = if (index == 0) "Open patch page" else link.label
        ActionButton(
            if (link.archived) "$name (archived)" else name,
            { actions.openLink(link.url) },
            color = if (index == 0) Palette.accent else Palette.text,
        )
    }
    links.lastOrNull()?.let { link -> ActionButton(link.label, { actions.openLink(link.url) }) }
    links.firstOrNull()?.let { link -> ActionButton("QR code", { actions.showQr(link.url) }) }
}
