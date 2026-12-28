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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

private val PROGRAMS = listOf(".exe", ".dll", ".bat", ".cmd", ".ps1", ".msi")

/** Leads through installing or undoing one patch. */
@Composable
internal fun PatchingScreen(
    patching: Patching,
    model: PatchingModel,
    onBack: () -> Unit,
    openLink: (String) -> Unit,
    openGameNative: (() -> Unit)?,
    play: (() -> Unit)?,
    focusOnShow: Boolean,
) = when (val step = patching.step) {
    is PatchingStep.Warning -> {
        AskAboutWarning(patching, step, model, onBack, focusOnShow)
    }

    is PatchingStep.GettingFile -> {
        GetFile(patching, step, model, onBack, openLink, focusOnShow)
    }

    is PatchingStep.ChoosingFile -> {
        // Each folder starts at its top.
        key(step.listing) { ChooseFile(patching, step, model, onBack, focusOnShow) }
    }

    is PatchingStep.ChoosingDownload -> {
        ChooseDownload(patching, step, model, onBack, openLink, focusOnShow)
    }

    is PatchingStep.Downloading -> {
        val received = sizeText(step.received)
        val text = step.size?.let { "$received of ${sizeText(it)}" } ?: received
        ProgressPage("Downloading", "${step.name}, $text.", patching, focusOnShow, PageButton("Cancel", onBack))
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
                step.cancelling -> "Putting the game back."
                step.progress < 1f -> "${percent(step.progress)}. Unpacking the patch."
                else -> "Your game is backed up, then the patch is copied."
            }
        val cancel = PageButton("Cancel", model::cancelInstall, enabled = !step.cancelling)
        ProgressPage("Installing", text, patching, focusOnShow, cancel)
    }

    is PatchingStep.UsingGameNative -> {
        UseGameNative(patching, step, onBack, openGameNative, openLink, focusOnShow)
    }

    is PatchingStep.Preparing -> {
        val cancel = PageButton("Cancel", onBack)
        ProgressPage("Getting the patch ready", "${percent(step.progress)}.", patching, focusOnShow, cancel)
    }

    is PatchingStep.InGameNative -> {
        RunScript(patching, step, onBack, openGameNative, focusOnShow)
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
        ProgressPage("Undoing the patch", "The original files are put back.", patching, focusOnShow, null)
    }

    is PatchingStep.Finished -> {
        val buttons =
            listOfNotNull(
                play?.takeIf { step.canPlay }?.let { PageButton("Play", it, main = true) },
                PageButton("Back to patches", onBack),
            )
        Page(step.title, patching, focusOnShow, buttons) {
            item(key = "text") { Sentence(step.message) }
        }
    }
}

/** @param value from 0 to 1, or null when it is not known. */
@Composable
internal fun Progress(value: Float?) =
    if (value == null) {
        LinearProgressIndicator(Modifier.fillMaxWidth(), color = Palette.text, trackColor = Palette.raised)
    } else {
        LinearProgressIndicator(
            progress = { value },
            color = Palette.text,
            trackColor = Palette.raised,
            gapSize = 0.dp,
            drawStopIndicator = {},
            modifier = Modifier.fillMaxWidth(),
        )
    }

private fun percent(value: Float) = "${(value * 100).toInt()}%"

/** For steps where the user only waits. The artwork behind it shows how far it is. */
@Composable
private fun ProgressPage(
    title: String,
    text: String,
    patching: Patching,
    focusOnShow: Boolean,
    button: PageButton?,
) = Row(
    horizontalArrangement = Arrangement.spacedBy(24.dp),
    verticalAlignment = Alignment.Bottom,
    modifier = Modifier.fillMaxSize().padding(margin),
) {
    val first = remember { FocusRequester() }
    LaunchedEffect(title) { if (focusOnShow && button != null) first.requestFocus() }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f)) {
        Heading(title)
        Text(
            patching.game.title,
            style = if (LocalRoomy.current) Type.smallHero else Type.title,
            color = Palette.text,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(text, style = Type.body, color = Palette.muted)
        Progress(patching.step.progress)
    }
    button?.let {
        ActionButton(it.text, it.onClick, Modifier.focusRequester(first), enabled = it.enabled, overArt = true)
    }
}

private class PageButton(
    val text: String,
    val onClick: () -> Unit,
    val enabled: Boolean = true,
    val main: Boolean = false,
)

/** @param focused which of the [buttons] gets the focus. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Page(
    title: String,
    patching: Patching,
    focusOnShow: Boolean,
    buttons: List<PageButton>,
    focused: Int = 0,
    content: LazyListScope.() -> Unit = {},
) {
    val first = remember { FocusRequester() }
    LaunchedEffect(title) { if (focusOnShow && buttons.isNotEmpty()) first.requestFocus() }
    LazyColumn(
        contentPadding = PaddingValues(horizontal = margin, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item(key = "header") {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(title, style = Type.title, color = Palette.text, modifier = Modifier.semantics { heading() })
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
                            if (index == focused) Modifier.focusRequester(first) else Modifier,
                            button.enabled,
                            button.main,
                        )
                    }
                }
            }
        }
        content()
    }
}

/** What this step is about, in one or two short sentences. */
@Composable
private fun Sentence(text: String) = Text(text, style = Type.body, color = Palette.text)

@Composable
private fun GetFile(
    patching: Patching,
    step: PatchingStep.GettingFile,
    model: PatchingModel,
    onBack: () -> Unit,
    openLink: (String) -> Unit,
    focusOnShow: Boolean,
) = Page(
    "Get the file",
    patching,
    focusOnShow,
    listOf(
        PageButton(if (step.opened) "Open the site again" else "Open the site", { openLink(step.link) }, main = true),
        PageButton("I have the file", model::chooseFile),
        PageButton("Back", onBack),
    ),
) {
    if (step.opened) item(key = "progress") { Progress(null) }
    item(key = "text") {
        Sentence(
            if (step.opened) {
                "Waiting for your download. This page goes on by itself."
            } else {
                "Download the patch from its site. This app does the rest."
            },
        )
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
                    "Choose the file of the patch.",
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
    val preview = step.preview
    val isCertain = step.isCertain
    // Otherwise nobody needs to know which file goes where.
    val suggestion = step.suggestion
    val hasToChoose = !suggestion.isCertain || step.place != suggestion.place || step.problem != null
    var details by remember { mutableStateOf(false) }
    val showsDetails = details || hasToChoose
    val install =
        PageButton(if (isCertain) "Install" else "Yes, install here", model::install, main = true)
            .takeIf { preview != null }
    val more = PageButton(if (details) "Hide details" else "Details", { details = !details }).takeIf { !hasToChoose }
    Page(
        if (isCertain) "Ready to install" else "Is this the right place?",
        patching,
        focusOnShow,
        listOfNotNull(install, PageButton("Back", onBack), more),
    ) {
        step.problem?.let { item(key = "problem") { Notice(messageFor(it)) } }
        if (preview != null) {
            item(key = "text") {
                Sentence(
                    if (isCertain) {
                        "Your game is backed up first. Only install patches that you trust."
                    } else {
                        "Compare these folders with what the site of the patch says."
                    },
                )
            }
            item(key = "file") { Text(fileName(step.file), style = Type.body, color = Palette.muted) }
            if ((preview.added + preview.replaced).any { file ->
                    PROGRAMS.any { file.endsWith(it, ignoreCase = true) }
                }
            ) {
                item(key = "programs") {
                    Notice("This patch adds a program. The site may say that you have to start it.")
                }
            }
        }
        if (!showsDetails) return@Page
        item(key = "from") {
            ChoiceRow(
                "Take: ${step.place.archiveFolder.ifEmpty { "everything in the archive" }}",
                "Change",
                enabled = step.suggestion.archiveFolders.isNotEmpty(),
            ) { model.choosePlace(inArchive = true) }
        }
        item(key = "to") {
            ChoiceRow(
                "Put in: ${step.place.gameFolder.ifEmpty { "the main folder of the game" }}",
                "Change",
                enabled = step.suggestion.gameFolders.isNotEmpty(),
            ) { model.choosePlace(inArchive = false) }
        }
        if (preview == null) return@Page
        if (preview.skipped > 0) {
            item(key = "skipped") {
                Text("${fileCount(preview.skipped)} left out.", style = Type.body, color = Palette.muted)
            }
        }
        files("Replaced, with a backup", preview.replaced)
        files("Added", preview.added)
    }
}

private fun fileName(path: String) = path.substringAfterLast('/').substringAfterLast('\\')

private fun LazyListScope.files(
    title: String,
    files: List<String>,
) {
    if (files.isEmpty()) return
    item(key = title) { Heading("$title (${files.size})", Modifier.padding(top = 6.dp)) }
    items(files, key = { "$title $it" }) {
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
    openLink: (String) -> Unit,
    focusOnShow: Boolean,
) = Page(
    "Install with GameNative",
    patching,
    focusOnShow,
    listOfNotNull(
        patching.link?.takeIf { step.file == null }?.let { PageButton("Open the site", { openLink(it) }, main = true) },
        openGameNative?.let { PageButton("Open GameNative", it, main = step.file != null) },
        PageButton("Back", onBack),
    ),
) {
    item(key = "file") {
        Notice(
            if (step.file == null) {
                "First download the patch from its site. It has to be a ZIP, 7Z or RAR file."
            } else {
                "The patch is in your downloads: ${step.file}"
            },
        )
    }
    val steps =
        listOf(
            "In GameNative, open ${patching.game.title}. Press the gear, then “Manage Nexus Mods”.",
            "In “Import”, press “Choose archive” and pick the file. Then press “Import mod”.",
            "In “Placement”, check the folders, then press “Apply mod”.",
        )
    itemsIndexed(steps) { index, text ->
        Text("${index + 1}. $text", style = Type.body, color = Palette.text)
    }
    item(key = "undo") {
        Text(
            "To undo it, disable the patch in the “Mods” tab there.",
            style = Type.body,
            color = Palette.muted,
        )
    }
}

private fun problemOf(status: PreparedStatus) =
    when (status) {
        PreparedStatus.NO_GAME, PreparedStatus.UNDO_NO_GAME -> {
            "The files of the game were not found there. Open the container of this game, not of another one."
        }

        PreparedStatus.FAILED -> {
            "It did not work, and the game is as it was. The patch may be for another version of the game, or there " +
                "is not enough free space."
        }

        PreparedStatus.UNDO_FAILED -> {
            "Not all original files could be put back. Close the game, then start undo.bat."
        }

        else -> {
            null
        }
    }

/** For games that only programs inside GameNative can change. */
@Composable
private fun RunScript(
    patching: Patching,
    step: PatchingStep.InGameNative,
    onBack: () -> Unit,
    openGameNative: (() -> Unit)?,
    focusOnShow: Boolean,
) = Page(
    if (step.undo) "Undo in GameNative" else "Ready to install",
    patching,
    focusOnShow,
    listOfNotNull(
        openGameNative?.let { PageButton("Open GameNative", it, main = true) },
        PageButton("Back", onBack),
    ),
) {
    problemOf(step.patch.status)?.let { item(key = "problem") { Notice(it) } }
    val script = if (step.undo) "undo.bat" else "install.bat"
    val path = (listOf("D:") + step.patch.place).joinToString(", then ")
    val steps =
        listOfNotNull(
            "In GameNative, open the menu of ${patching.game.title} and choose “Open container”.",
            "In the window that appears, open $path.",
            "Double-tap $script and wait until it says “Done”.",
            step.patch.program?.takeIf { !step.undo }?.let {
                "The program of the patch, $it, starts after a backup. The black window tells the folder of the game."
            },
            "Close it and come back here.",
        )
    itemsIndexed(steps) { index, text ->
        Text("${index + 1}. $text", style = Type.body, color = Palette.text)
    }
    (step.patch.program ?: step.patch.tool)?.takeIf { !step.undo }?.let {
        item(key = "trust") {
            Text(
                "This runs a program of the patch ($it), so only go on if you trust it.",
                style = Type.body,
                color = Palette.muted,
            )
        }
    }
    item(key = "keep") {
        Text(
            if (step.undo && step.patch.program != null) {
                "This puts the original files back. Files that the program added stay."
            } else {
                "Keep the folder “${step.patch.place.first()}” in your downloads: undoing needs it."
            },
            style = Type.body,
            color = Palette.muted,
        )
    }
}

@Composable
private fun AskAboutWarning(
    patching: Patching,
    step: PatchingStep.Warning,
    model: PatchingModel,
    onBack: () -> Unit,
    focusOnShow: Boolean,
) = Page(
    "This patch may be dangerous",
    patching,
    focusOnShow,
    listOf(PageButton("Install anyway", model::ignoreWarning), PageButton("Back", onBack)),
    // As for programs.
    focused = 1,
) {
    item(key = "warning") { Notice("${patching.patch?.source ?: "The notes"}: “${step.text}”") }
    item(key = "text") {
        Sentence("This app cannot check files for viruses. Only go on if you are sure that this patch is safe.")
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
    "Ready to install",
    patching,
    focusOnShow,
    listOf(PageButton("Back up and start", model::runProgram, main = true), PageButton("Back", onBack)),
    // Nobody should start a program by pressing a button once too often.
    focused = 1,
) {
    step.problem?.let { item(key = "problem") { Notice(messageFor(it)) } }
    item(key = "text") {
        Sentence(
            "This patch has its own program: ${step.info.inArchive ?: step.file.name}. It can change anything on " +
                "this device, so only start it if you trust it.",
        )
    }
    item(key = "backup") {
        Text(
            "Close the game. It is backed up first (${sizeText(step.info.backupSize)}).",
            style = Type.body,
            color = Palette.muted,
        )
    }
}

/** The user may have to give it to the installer. */
@Suppress("DEPRECATION") // Its replacement cannot copy text in shared code yet.
@Composable
private fun GameFolder(path: String) {
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 6.dp)) {
        Text("If it asks for the game, choose this folder:", style = Type.body, color = Palette.muted)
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
                "Follow the window of the patch" to
                    listOf(PageButton("I have closed it", model::confirmProgramDone))
            }

            ProgramStep.Ended -> {
                "Is it finished?" to
                    listOf(PageButton("Yes", model::confirmProgramDone, main = true))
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
                    Sentence("It may take a moment to appear. Close it when it is done.")
                }
                item(key = "folder") { GameFolder(step.gameFolder) }
            }

            ProgramStep.Ended -> {
                item(key = "text") { Sentence("If another window of the patch is still open, wait for it.") }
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
        PageButton(if (answer is UndoAnswer.Changed) "Undo the rest" else "Undo patch", model::undo, main = true)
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
                        "The original files of the game are put back."
                    }
                },
            )
        }
        if (answer is UndoAnswer.Changed) files("Changed since", answer.files)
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
