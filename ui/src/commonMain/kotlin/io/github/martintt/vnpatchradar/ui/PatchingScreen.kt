package io.github.martintt.vnpatchradar.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp

/** How many files are listed before the user asks for all of them. */
private const val FEW_FILES = 6

private val PROGRAMS = listOf(".exe", ".dll", ".bat", ".cmd", ".ps1", ".msi")

/** Leads through installing or undoing one patch. */
@Composable
internal fun PatchingScreen(
    patching: Patching,
    model: PatchingModel,
    onBack: () -> Unit,
    openLink: (String) -> Unit,
    openGameNative: (() -> Unit)?,
    focusOnShow: Boolean,
) = when (val step = patching.step) {
    is PatchingStep.ChoosingFile -> {
        // Each folder starts at its top.
        key(step.listing) { ChooseFile(patching, step, model, onBack, focusOnShow) }
    }

    is PatchingStep.ChoosingDownload -> {
        ChooseDownload(patching, step, model, onBack, openLink, focusOnShow)
    }

    is PatchingStep.Downloading -> {
        val size = step.size?.takeIf { it > 0 }
        Page("Downloading", patching, focusOnShow, listOf(PageButton("Cancel", onBack))) {
            item(key = "progress") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Progress(size?.let { step.received.toFloat() / it })
                    val received = sizeText(step.received)
                    Text(
                        "${step.name}, ${if (size == null) received else "$received of ${sizeText(size)}"}.",
                        style = Type.body,
                        color = Palette.text,
                    )
                }
            }
        }
    }

    PatchingStep.Checking -> {
        Page("Checking the file", patching, focusOnShow, listOf(PageButton("Back", onBack)))
    }

    is PatchingStep.Previewing -> {
        Preview(patching, step, model, onBack, focusOnShow)
    }

    is PatchingStep.ChoosingPlace -> {
        ChoosePlace(patching, step, model, onBack, focusOnShow)
    }

    is PatchingStep.Installing -> {
        val text =
            when {
                step.cancelling -> "Putting the game back as it was."
                step.progress < 1f -> "Unpacking, ${(step.progress * 100).toInt()} %."
                else -> "Backing up the original files and putting the new ones in place."
            }
        val cancel = PageButton("Cancel", model::cancelInstall, enabled = !step.cancelling)
        Page("Installing", patching, focusOnShow, listOf(cancel)) {
            item(key = "progress") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Progress(step.progress)
                    Text(text, style = Type.body, color = Palette.text)
                }
            }
        }
    }

    is PatchingStep.UsingGameNative -> {
        UseGameNative(patching, step, onBack, openGameNative, focusOnShow)
    }

    is PatchingStep.AskingProgram -> {
        AskProgram(patching, step, model, onBack, focusOnShow)
    }

    is PatchingStep.RunningProgram -> {
        RunProgram(patching, step, model, focusOnShow)
    }

    is PatchingStep.AskingUndo -> {
        AskUndo(patching, step, model, onBack, focusOnShow)
    }

    PatchingStep.Undoing -> {
        Page("Undoing the patch", patching, focusOnShow, emptyList()) {
            item(key = "text") { Notice("Putting the original files back. Leave this app open.") }
        }
    }

    is PatchingStep.Finished -> {
        Page("Done", patching, focusOnShow, listOf(PageButton("Back to patches", onBack))) {
            item(key = "text") { Notice(step.message) }
        }
    }
}

/** @param value from 0 to 1, or null when it is not known. */
@Composable
private fun Progress(value: Float?) =
    if (value == null) {
        LinearProgressIndicator(Modifier.fillMaxWidth(), color = Palette.accent, trackColor = Palette.raised)
    } else {
        LinearProgressIndicator(
            progress = { value },
            color = Palette.accent,
            trackColor = Palette.raised,
            modifier = Modifier.fillMaxWidth(),
        )
    }

private class PageButton(
    val text: String,
    val onClick: () -> Unit,
    val color: Color = Palette.text,
    val enabled: Boolean = true,
)

/** The first of the [buttons] gets the focus. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Page(
    title: String,
    patching: Patching,
    focusOnShow: Boolean,
    buttons: List<PageButton>,
    content: LazyListScope.() -> Unit = {},
) {
    val first = remember { FocusRequester() }
    LaunchedEffect(title) { if (focusOnShow && buttons.isNotEmpty()) first.requestFocus() }
    LazyColumn(
        contentPadding = PaddingValues(24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item(key = "header") {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Heading(title)
                    Text("${patching.title}, for ${patching.game.title}", style = Type.body, color = Palette.muted)
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    buttons.forEachIndexed { index, button ->
                        ActionButton(
                            button.text,
                            button.onClick,
                            if (index == 0) Modifier.focusRequester(first) else Modifier,
                            button.color,
                            button.enabled,
                        )
                    }
                }
            }
        }
        content()
    }
}

@Composable
private fun ChooseFile(
    patching: Patching,
    step: PatchingStep.ChoosingFile,
    model: PatchingModel,
    onBack: () -> Unit,
    focusOnShow: Boolean,
) {
    val listing = step.listing
    val up = listing?.parent?.let { PageButton("Folder above", { model.browse(it) }) }
    Page("Which file is the patch?", patching, focusOnShow, listOfNotNull(PageButton("Back", onBack), up)) {
        step.problem?.let { item(key = "problem") { Notice(messageFor(it)) } }
        if (listing == null) return@Page
        item(key = "folder") {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 6.dp)) {
                Heading(listing.name)
                Text(
                    "Download the patch from its page first. ZIP and 7Z files work, and installers on a PC or Steam Deck.",
                    style = Type.body,
                    color = Palette.muted,
                )
            }
        }
        if (listing.entries.isEmpty()) item(key = "empty") { Notice("There are no folders or patch files here.") }
        items(listing.entries, key = { "file ${it.path}" }) { entry ->
            ChoiceRow(
                entry.name,
                if (entry.isFolder) {
                    "Folder"
                } else {
                    listOfNotNull(
                        sizeText(entry.size),
                        entry.date?.let(::readableDate),
                    ).joinToString(", ")
                },
            ) { if (entry.isFolder) model.browse(entry.path) else model.check(entry) }
        }
    }
}

@Composable
private fun ChooseDownload(
    patching: Patching,
    step: PatchingStep.ChoosingDownload,
    model: PatchingModel,
    onBack: () -> Unit,
    openLink: (String) -> Unit,
    focusOnShow: Boolean,
) {
    val problem = step.problem
    val title =
        when {
            problem != null -> "This could not be downloaded"
            step.files == null -> "Looking for the file"
            else -> "Which file do you want?"
        }
    val buttons =
        listOfNotNull(
            PageButton("Back", onBack),
            PageButton("Try again", model::findFiles).takeIf { problem != null },
            PageButton("Open patch page", { openLink(step.link) }).takeIf { problem != null || step.files != null },
        )
    Page(title, patching, focusOnShow, buttons) {
        problem?.let { item(key = "problem") { Notice(messageFor(it)) } }
        items(step.files.orEmpty(), key = { it.url }) { file ->
            ChoiceRow(file.name, file.size?.let(::sizeText)) { model.download(file) }
        }
    }
}

@Composable
private fun Preview(
    patching: Patching,
    step: PatchingStep.Previewing,
    model: PatchingModel,
    onBack: () -> Unit,
    focusOnShow: Boolean,
) {
    var showAll by remember(step.preview) { mutableStateOf(false) }
    val preview = step.preview
    val isCertain = step.isCertain
    val install =
        PageButton(
            if (isCertain) "Install" else "Yes, install here",
            model::install,
            Palette.accent,
        ).takeIf { preview != null }
    Page(
        if (isCertain) "Install this patch?" else "Is this the right place?",
        patching,
        focusOnShow,
        listOfNotNull(PageButton("Back", onBack), install),
    ) {
        step.problem?.let { item(key = "problem") { Notice(messageFor(it)) } }
        if (!isCertain && preview != null) {
            item(key = "uncertain") {
                Notice(
                    "It is not clear where the files belong. Compare the folders below with the instructions of the patch.",
                )
            }
        }
        item(key = "from") {
            ChoiceRow(
                "Take: ${step.place.archiveFolder.ifEmpty { "everything in the archive" }}",
                "Change",
                enabled = step.suggestion.archiveFolders.isNotEmpty(),
            ) { model.choosePlace(inArchive = true) }
        }
        item(key = "to") {
            val main =
                patching.game.game.folder
                    .orEmpty()
            val inside = step.place.gameFolder
            ChoiceRow(
                "Put in: ${if (inside.isEmpty()) "the main folder of the game" else inside}",
                "Change. The game is in $main",
                enabled = step.suggestion.gameFolders.isNotEmpty(),
            ) { model.choosePlace(inArchive = false) }
        }
        if (preview == null) return@Page
        if ((preview.added + preview.replaced).any { file -> PROGRAMS.any { file.endsWith(it, ignoreCase = true) } }) {
            item(key = "programs") {
                Notice(
                    "This patch contains programs, so only install it if you trust where it comes from. It may " +
                        "not work until you start one of them, so read its instructions too.",
                )
            }
        }
        if (preview.skipped > 0) {
            item(key = "skipped") {
                Text("${fileCount(preview.skipped)} left out.", style = Type.body, color = Palette.muted)
            }
        }
        files("Replaced, with a backup", preview.replaced, showAll)
        files("Added", preview.added, showAll)
        if (!showAll && (preview.added.size > FEW_FILES || preview.replaced.size > FEW_FILES)) {
            item(key = "all") { ActionButton("Show all files", { showAll = true }, Modifier.fillMaxWidth()) }
        }
    }
}

private fun LazyListScope.files(
    title: String,
    files: List<String>,
    showAll: Boolean,
) {
    if (files.isEmpty()) return
    item(key = title) { Heading("$title (${files.size})", Modifier.padding(top = 6.dp)) }
    items(if (showAll) files else files.take(FEW_FILES), key = { "$title $it" }) {
        Text(
            it,
            style = Type.body,
            color = Palette.text,
            // So that a controller can scroll through them.
            modifier =
                Modifier
                    .fillMaxWidth()
                    .focusRing()
                    .focusable()
                    .padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

@Composable
private fun ChoosePlace(
    patching: Patching,
    step: PatchingStep.ChoosingPlace,
    model: PatchingModel,
    onBack: () -> Unit,
    focusOnShow: Boolean,
) {
    val suggestion = step.from.suggestion
    val folders = if (step.inArchive) suggestion.archiveFolders else suggestion.gameFolders
    val current = with(step.from.place) { if (step.inArchive) archiveFolder else gameFolder }
    Page(
        if (step.inArchive) "Which part of the archive?" else "Which folder of the game?",
        patching,
        focusOnShow,
        listOf(PageButton("Back", onBack)),
    ) {
        items(listOf("") + folders, key = { "folder $it" }) { folder ->
            val main = if (step.inArchive) "Everything in the archive" else "The main folder of the game"
            ChoiceRow(folder.ifEmpty { main }, if (folder == current) "Chosen now" else null) { model.place(folder) }
        }
    }
}

/** The names are those of GameNative 1.4.2 in English. */
@Composable
private fun UseGameNative(
    patching: Patching,
    step: PatchingStep.UsingGameNative,
    onBack: () -> Unit,
    openGameNative: (() -> Unit)?,
    focusOnShow: Boolean,
) = Page(
    "Install with GameNative",
    patching,
    focusOnShow,
    listOfNotNull(
        openGameNative?.let { PageButton("Open GameNative", it, Palette.accent) },
        PageButton("Back", onBack),
    ),
) {
    item(key = "file") {
        Notice(
            if (step.file == null) {
                "First download the patch in your browser. It has to be a ZIP, 7Z or RAR file. GameNative does not " +
                    "run installers."
            } else {
                "The patch is in your downloads: ${step.file}"
            },
        )
    }
    val steps =
        listOf(
            "In GameNative, open ${patching.game.title}. Press Select or the gear, then “Manage Nexus Mods”. " +
                "You do not need an account there.",
            "Open the “Import” tab. Under “Import mod from device”, press “Choose archive” and pick the file in your " +
                "downloads. Then press “Import mod”.",
            "The “Placement” tab opens. Check that the files go into the same folders as those of the game. If not, " +
                "choose “Custom”.",
            "Press “Apply mod”. When it asks to overwrite files, agree: it backs them up first.",
        )
    itemsIndexed(steps) { index, text ->
        Text("${index + 1}. $text", style = Type.body, color = Palette.text)
    }
    item(key = "undo") {
        Text(
            "To undo it, disable the patch in the “Mods” tab there. This app does not know about it.",
            style = Type.body,
            color = Palette.muted,
        )
    }
}

@Composable
private fun AskProgram(
    patching: Patching,
    step: PatchingStep.AskingProgram,
    model: PatchingModel,
    onBack: () -> Unit,
    focusOnShow: Boolean,
) = Page(
    "Start this installer?",
    patching,
    focusOnShow,
    listOf(PageButton("Back", onBack), PageButton("Back up and start", model::runProgram, Palette.accent)),
) {
    step.problem?.let { item(key = "problem") { Notice(messageFor(it)) } }
    item(key = "risk") {
        Notice(
            "${step.info.inArchive ?: step.file.name} is a program. It can change anything on this " +
                "device that you can, and this app cannot check it. Only start it if you trust where it comes from.",
        )
    }
    if (step.info.inArchive != null) {
        item(key = "archive") {
            Text(
                "It is in ${step.file.name}, and changes the game itself. Copying the files would do nothing.",
                style = Type.body,
                color = Palette.text,
            )
        }
    }
    item(key = "backup") {
        Text(
            "The app first copies the whole game, ${sizeText(step.info.backupSize)}. Undoing puts the folder of the " +
                "game back, but not what the installer changes elsewhere. Close the game before you start.",
            style = Type.body,
            color = Palette.text,
        )
    }
    item(key = "folder") { GameFolder(step.info.gameFolder) }
}

/** The user may have to give it to the installer. */
@Suppress("DEPRECATION") // Its replacement cannot copy text in shared code yet.
@Composable
private fun GameFolder(path: String) {
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 6.dp)) {
        Heading("If the installer asks for the game")
        Text("Choose this folder:", style = Type.body, color = Palette.muted)
        Text(path, style = Type.strong, color = Palette.text)
        ActionButton(if (copied) "Copied" else "Copy the folder", {
            clipboard.setText(AnnotatedString(path))
            copied = true
        })
    }
}

@Composable
private fun RunProgram(
    patching: Patching,
    step: PatchingStep.RunningProgram,
    model: PatchingModel,
    focusOnShow: Boolean,
) {
    val now = step.now
    val (title, buttons) =
        when (now) {
            is ProgramStep.BackingUp -> {
                "Backing up the game" to listOf(PageButton("Cancel", model::cancelProgram))
            }

            ProgramStep.Running -> {
                "The installer is open" to
                    listOf(PageButton("I have closed it", model::confirmProgramDone))
            }

            ProgramStep.Ended -> {
                "Is the installer finished?" to
                    listOf(PageButton("Yes, it is finished", model::confirmProgramDone, Palette.accent))
            }

            ProgramStep.Comparing -> {
                "Looking at what changed" to emptyList()
            }
        }
    Page(title, patching, focusOnShow, buttons) {
        when (now) {
            is ProgramStep.BackingUp -> {
                item(key = "progress") { Progress(now.progress) }
            }

            ProgramStep.Running -> {
                item(key = "text") {
                    Notice(
                        "Follow its steps in its own window. It may take a moment to appear. This page goes on by " +
                            "itself when the installer closes. If it does not, use the button.",
                    )
                }
                item(key = "folder") { GameFolder(step.gameFolder) }
            }

            ProgramStep.Ended -> {
                item(key = "text") { Notice("Some installers go on in another window. Wait until all are closed.") }
            }

            ProgramStep.Comparing -> {
                item(key = "progress") { Progress(null) }
            }
        }
    }
}

@Composable
private fun AskUndo(
    patching: Patching,
    step: PatchingStep.AskingUndo,
    model: PatchingModel,
    onBack: () -> Unit,
    focusOnShow: Boolean,
) {
    val answer = step.answer
    val undo =
        PageButton(if (answer is UndoAnswer.Changed) "Undo the rest" else "Undo patch", model::undo, Palette.accent)
            .takeIf { answer !is UndoAnswer.Covered }
    Page("Undo this patch?", patching, focusOnShow, listOfNotNull(PageButton("Back", onBack), undo)) {
        step.problem?.let { item(key = "problem") { Notice(messageFor(it)) } }
        item(key = "text") {
            Notice(
                when (answer) {
                    is UndoAnswer.Changed -> {
                        "These files changed after the patch was installed, for example by an update of the game. " +
                            "They will stay as they are now. Everything else is put back."
                    }

                    is UndoAnswer.Covered -> {
                        "Another patch was installed over this one. Undo that first: ${answer.titles.joinToString()}."
                    }

                    else -> {
                        "The files that the patch added to the game are removed, and the original files are put back."
                    }
                },
            )
        }
        if (answer is UndoAnswer.Changed) files("Changed since", answer.files, showAll = true)
    }
}

@Composable
private fun ChoiceRow(
    text: String,
    detail: String?,
    enabled: Boolean = true,
    onChoose: () -> Unit,
) = Row(
    verticalAlignment = Alignment.CenterVertically,
    modifier =
        Modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .clip(CornerShape)
            .background(Palette.surface)
            .focusRing()
            .clickable(enabled = enabled, role = Role.Button, onClick = onChoose)
            .padding(horizontal = 14.dp, vertical = 10.dp),
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(text, style = Type.strong, color = Palette.text)
        detail?.let { Text(it, style = Type.label, color = Palette.muted) }
    }
}

private fun fileCount(count: Int) = if (count == 1) "1 file" else "$count files"

internal fun sizeText(bytes: Long): String =
    when {
        bytes >= 1_000_000_000 -> "${bytes / 1_000_000_000}.${bytes / 100_000_000 % 10} GB"
        bytes >= 1_000_000 -> "${bytes / 1_000_000} MB"
        else -> "${(bytes + 999) / 1000} KB"
    }
