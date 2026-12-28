package io.github.martintt.vnpatchradar.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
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
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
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
 * @property openPatchLink does the same for a page of a patch.
 * @property install lets the user choose a file to install, for a patch or one that is not listed. Null where that is
 * not possible.
 * @property get starts installing a patch in the easiest way. Null where that is not possible.
 * @property mark remembers whether the game has a patch that this app did not install.
 * @property changeMatch and [removeMatch] are for games that the user matched.
 */
internal class DetailsActions(
    val openLink: (String) -> Unit,
    val showQr: (String) -> Unit,
    val back: (() -> Unit)?,
    val changeMatch: (InstalledGame) -> Unit,
    val removeMatch: (InstalledGame) -> Unit,
    val install: ((Patch?) -> Unit)? = null,
    val get: ((Patch) -> Unit)? = null,
    val undo: (InstalledPatchInfo) -> Unit = {},
    val mark: (Patch, Boolean) -> Unit = { _, _ -> },
    val openPatchLink: (Patch, String) -> Unit = { _, url -> openLink(url) },
    val checkDownload: () -> Unit = {},
    val dismissDownload: () -> Unit = {},
    val allowFileAccess: () -> Unit = {},
)

/**
 * @param focusOnShow moves the focus here, after which [onFocused] is called.
 * @param outOfReach why patches cannot be installed for this game, if that is so on a device where they can be.
 */
@Composable
internal fun DetailsScreen(
    game: LibraryGame,
    state: AppState,
    today: String,
    actions: DetailsActions,
    focusOnShow: Boolean,
    onFocused: () -> Unit,
    outOfReach: FileAccess? = null,
) {
    val first = remember { FocusRequester() }
    if (focusOnShow) {
        LaunchedEffect(game.id) {
            first.requestFocus()
            onFocused()
        }
    }
    val download = state.download?.takeIf { it.game.id == game.id }
    val downloaded = download?.file
    val list = rememberLazyListState()
    val offer = remember { FocusRequester() }
    val showsFocus = LocalInputMode.current.showsFocus
    LaunchedEffect(downloaded) {
        if (downloaded == null) return@LaunchedEffect
        // The user was further down, at the button that opened the page.
        list.scrollToItem(0)
        if (showsFocus) offer.requestFocus()
    }
    var showOtherLanguages by remember(game.id) { mutableStateOf(false) }
    val settings = state.settings
    val groups = game.patches?.let { groupPatches(it, settings) }
    val installed = state.installed.filter { it.gameKey == game.game.key }
    val expected = download?.takeIf { it.waiting && it.file == null }?.patch?.id
    val installedIds = state.installedIn(game)
    val undoable = installed.map { it.patchId }.toSet()

    LazyColumn(
        state = list,
        contentPadding = PaddingValues(horizontal = margin, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item(key = "header") { Header(game, actions, Modifier.focusRequester(first)) }
        if (download != null && downloaded != null) {
            item(key = "download") { DownloadCard(download.patch, downloaded, actions, Modifier.focusRequester(offer)) }
        }
        if (outOfReach != null) item(key = "out of reach") { OutOfReachCard(outOfReach, actions.allowFileAccess) }
        if (installed.isNotEmpty()) {
            item(key = "installed") { SectionTitle("Installed (${installed.size})") }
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

        val yours = "In ${settings.languagesLabel()}"
        patchGroup(yours, groups.yourLanguages, installedIds, undoable, expected, today, actions)
        if (groups.yourLanguages.isEmpty() && groups.count > 0 && settings.languages.isNotEmpty()) {
            item(key = "none yours") {
                Text("No patch in ${settings.languagesLabel()}.", style = Type.body, color = Palette.muted)
            }
        }
        patchGroup("Restoration / 18+", groups.restoration, installedIds, undoable, expected, today, actions)
        patchGroup("Fixes and extras", groups.other, installedIds, undoable, expected, today, actions)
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
                patchGroup(
                    "Other languages",
                    groups.otherLanguages,
                    installedIds,
                    undoable,
                    expected,
                    today,
                    actions,
                )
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

/** Starts a part of the list, with a thin line below it. */
@Composable
private fun SectionTitle(text: String) =
    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 14.dp)) {
        Heading(text)
        Box(Modifier.fillMaxWidth().height(1.dp).background(Palette.line))
    }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Header(
    game: LibraryGame,
    actions: DetailsActions,
    first: Modifier,
) = Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
    var showsOptions by remember(game.id) { mutableStateOf(false) }
    val options =
        @Composable { modifier: Modifier ->
            ActionButton(
                if (showsOptions) "Fewer options" else "Options",
                { showsOptions = !showsOptions },
                modifier,
            )
        }
    actions.back?.let {
        Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
            BackButton(it, first)
            options(Modifier)
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            game.title,
            style = if (LocalRoomy.current && game.title.length <= SHORT_TITLE) Type.smallHero else Type.title,
            color = Palette.text,
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        if (actions.back == null) options(first)
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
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
            listOfNotNull(
                storeName(game.game.store),
                "in ${languages.joinToString()}".takeIf { languages.isNotEmpty() },
            ).joinToString(", "),
            style = Type.body,
            color = Palette.muted,
        )
    }
    if (showsOptions) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ActionButton("Game on VNDB", { actions.openLink("https://vndb.org/${game.visualNovel.vndbId}") })
            actions.install?.let { ActionButton("Install another patch", { it(null) }) }
            if (game.matchedByHand) {
                ActionButton("Change match", { actions.changeMatch(game.game) })
                ActionButton("Remove match", { actions.removeMatch(game.game) })
            }
        }
    }
}

@Composable
private fun BackButton(
    onClick: () -> Unit,
    modifier: Modifier,
) = Row(
    horizontalArrangement = Arrangement.spacedBy(6.dp),
    verticalAlignment = Alignment.CenterVertically,
    modifier =
        modifier
            .heightIn(min = 48.dp)
            .clip(PillShape)
            .focusRing(PillShape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(end = 18.dp),
) {
    Icon(Icons.back, contentDescription = null, tint = Palette.text)
    Text("Back to library", style = Type.strong, color = Palette.text)
}

/** Longer titles would take the space of the patches. */
private const val SHORT_TITLE = 28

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
    patches: List<Patch>,
    installed: Set<String>,
    undoable: Set<String>,
    expected: String?,
    today: String,
    actions: DetailsActions,
) {
    if (patches.isEmpty()) return
    item(key = title) { SectionTitle(title) }
    val names = patches.groupingBy(::shortName).eachCount()
    items(patches, key = { "${it.source} ${it.id}" }) {
        PatchCard(
            it,
            names.getValue(shortName(it)) > 1,
            it.id in installed,
            isMarked = it.id in installed && it.id !in undoable,
            isExpected = it.id == expected,
            today,
            actions,
        )
    }
}

/** Offers the file, but never installs it without the preview. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DownloadCard(
    patch: Patch,
    file: FileEntry,
    actions: DetailsActions,
    first: Modifier,
) = Column(
    verticalArrangement = Arrangement.spacedBy(8.dp),
    modifier =
        Modifier
            .fillMaxWidth()
            .background(Palette.raised, CornerShape)
            .border(2.dp, Palette.text, CornerShape)
            .padding(14.dp),
) {
    Heading("New download")
    Text("${file.name}, ${sizeText(file.size)}", style = Type.strong, color = Palette.text)
    Text("Is this the file of “${patch.title}”?", style = Type.body, color = Palette.muted)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ActionButton("Yes", actions.checkDownload, first, main = true)
        ActionButton("No", actions.dismissDownload)
    }
}

/** Tells what to do so that patches can be installed. */
@Composable
private fun OutOfReachCard(
    access: FileAccess,
    onAllow: () -> Unit,
) = Column(
    verticalArrangement = Arrangement.spacedBy(8.dp),
    modifier = Modifier.fillMaxWidth().background(Palette.raised, CornerShape).padding(14.dp),
) {
    Text(
        when (access) {
            FileAccess.MISSING -> "Let this app install patches"
            FileAccess.UNSUPPORTED -> "Patches cannot be installed here"
            else -> "GameNative installs the patches of this game"
        },
        style = Type.strong,
        color = Palette.text,
    )
    Text(
        when (access) {
            FileAccess.MISSING -> {
                "For games on an SD card or USB drive, allow it access to all files. It only uses games of " +
                    "GameNative, your downloads and folders that you open."
            }

            FileAccess.ALLOWED -> {
                "This app gets the patch ready and shows you how. If the game is on an SD card or USB drive, start " +
                    "it once in GameNative, then scan again."
            }

            FileAccess.PRIVATE_GAMES -> {
                "This edition of GameNative keeps its games private. This app shows you how."
            }

            FileAccess.UNSUPPORTED -> {
                "That needs Android 11 or newer."
            }
        },
        style = Type.body,
        color = Palette.muted,
    )
    if (access == FileAccess.MISSING) ActionButton("Allow access", onAllow, main = true)
}

@Composable
private fun InstalledCard(
    patch: InstalledPatchInfo,
    actions: DetailsActions,
) = Row(
    horizontalArrangement = Arrangement.spacedBy(12.dp),
    verticalAlignment = Alignment.CenterVertically,
    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.weight(1f)) {
        Text(patch.title, style = Type.strong, color = Palette.text)
        if (patch.halfUndone) {
            Text(
                "Undoing it did not finish. Close the game, then undo it again.",
                style = Type.body,
                color = Palette.accent,
            )
        }
    }
    ActionButton("Undo patch", { actions.undo(patch) })
}

/**
 * @param hasTwin whether another patch has the same short name.
 * @param isMarked whether the game has the patch without this app having installed it.
 */
@Composable
private fun PatchCard(
    patch: Patch,
    hasTwin: Boolean,
    isInstalled: Boolean,
    isMarked: Boolean,
    isExpected: Boolean,
    today: String,
    actions: DetailsActions,
) = Column(
    verticalArrangement = Arrangement.spacedBy(8.dp),
    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
) {
    var showsMore by remember { mutableStateOf(false) }
    val name = shortName(patch)
    val links = patch.links.filter { it.url.startsWith("https://") || it.url.startsWith("http://") }
    val get = actions.get?.takeUnless { isInstalled }
    val page = links.firstOrNull().takeIf { actions.get == null }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.weight(1f)) {
            Text(name, style = Type.strong, color = Palette.text)
            if (hasTwin && name != patch.title) Text(patch.title, style = Type.body, color = Palette.text)
            PatchStatus(summary(patch, isInstalled, today), isInstalled, Palette.muted, Type.body)
        }
        get?.let { ActionButton("Install", { it(patch) }, main = true) }
        page?.let { ActionButton(pageName(it), { actions.openPatchLink(patch, it.url) }, main = true) }
        ActionButton(if (showsMore) "Less" else "More", { showsMore = !showsMore })
    }
    patch.warning?.let { Notice("Warning on ${patch.source}: “$it”") }
    if (isExpected) {
        Text("Waiting for your download.", style = Type.body, color = Palette.accent)
    }
    if (showsMore) {
        PatchDetails(patch, links, isInstalled, isMarked, actions, showsTitle = !hasTwin && name != patch.title)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PatchDetails(
    patch: Patch,
    links: List<PatchLink>,
    isInstalled: Boolean,
    canUnmark: Boolean,
    actions: DetailsActions,
    showsTitle: Boolean,
) {
    val first = remember { FocusRequester() }
    val showsFocus = LocalInputMode.current.showsFocus
    // From the button above, the arrows would skip these.
    LaunchedEffect(Unit) { if (showsFocus && (links.isNotEmpty() || actions.install != null)) first.requestFocus() }
    if (showsTitle) Text(patch.title, style = Type.body, color = Palette.text)
    val edition =
        when (patch.editionMatch) {
            EditionMatch.FOR_INSTALLED -> "For your version"
            EditionMatch.MENTIONS_INSTALLED -> "Mentions your version"
            EditionMatch.UNKNOWN -> "Edition unknown"
        }
    Text("${dateText(patch)}. ${typeText(patch)}. $edition.", style = Type.body, color = Palette.muted)
    patch.notes?.let { Text(it, style = Type.body, color = Palette.text) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val buttons =
            buildList<Pair<String, () -> Unit>> {
                actions.install?.let { add("Install from a file" to { it(patch) }) }
                links.forEachIndexed { index, link ->
                    // Without a way to install, the card itself has the first link.
                    if (index > 0 || actions.get != null) {
                        val name = if (index == 0) pageName(link) else link.label
                        add(name to { actions.openPatchLink(patch, link.url) })
                    }
                }
                links.firstOrNull()?.let { link -> add("QR code" to { actions.showQr(link.url) }) }
                if (!isInstalled) {
                    add("I already have it" to { actions.mark(patch, true) })
                } else if (canUnmark) {
                    add("I do not have it" to { actions.mark(patch, false) })
                }
            }
        buttons.forEachIndexed { index, (name, onClick) ->
            ActionButton(name, onClick, if (index == 0) Modifier.focusRequester(first) else Modifier)
        }
    }
}

private fun pageName(link: PatchLink) = if (link.archived) "Open patch page (archived)" else "Open patch page"

/** Says what the patch is for. The title of a patch is mostly that of the game. */
internal fun shortName(patch: Patch): String =
    when (patch.type) {
        PatchType.LANGUAGE -> {
            val languages = patch.languages.map(::languageName).sorted()
            if (languages.isEmpty()) patch.title else "${languages.joinToString()} translation"
        }

        PatchType.RESTORATION -> {
            "Restoration patch"
        }

        PatchType.OTHER -> {
            patch.title
        }
    }

private fun summary(
    patch: Patch,
    isInstalled: Boolean,
    today: String,
) = listOfNotNull(
    "Installed".takeIf { isInstalled },
    if (patch.official) "Official" else "Fan-made",
    if (patch.isOut(today)) patch.released?.take(YEAR_LENGTH) else "Not out yet",
    "Partial".takeIf { patch.completeness == Completeness.PARTIAL },
    "Trial".takeIf { patch.completeness == Completeness.TRIAL },
    "Machine translated".takeIf { patch.machineTranslated },
    "18+".takeIf { patch.adult },
).joinToString(" · ")

private const val YEAR_LENGTH = 4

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
