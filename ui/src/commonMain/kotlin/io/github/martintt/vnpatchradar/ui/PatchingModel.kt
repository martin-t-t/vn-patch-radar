package io.github.martintt.vnpatchradar.ui

import io.github.martintt.vnpatchradar.core.Patch
import io.github.martintt.vnpatchradar.core.download.DownloadableFile
import io.github.martintt.vnpatchradar.core.download.downloadSourceOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.seconds

/** After this, a new file probably has nothing to do with the page that was opened. */
private val DOWNLOAD_TIME = 1.hours

/** How often to look for the result of a script in GameNative. */
private val RESULT_PAUSE = 2.seconds

/** Leaves enough of the name of the file. */
private const val MAX_TITLE = 40

/** So many more bytes of a download are worth showing. */
private const val NEWS = 256 * 1024L

private fun finished(result: ProgramResult?) =
    if (result == null) {
        PatchingStep.Finished(
            "The patch did not change the game. On Steam Deck, another version of Proton can help.",
            title = "Nothing changed",
        )
    } else {
        installed
    }

private val installed = PatchingStep.Finished("The patch is installed. You can undo it at any time.", canPlay = true)

private val alreadyThere =
    PatchingStep.Finished(
        "Your game already has all files of this patch, so nothing had to change.",
        title = "Already installed",
        canPlay = true,
    )

private fun finished(preview: PatchPreview) =
    if (preview.replaced.isEmpty()) {
        installed.copy("The patch is installed, but it only added files. If the game looks the same, see its page.")
    } else {
        installed
    }

/**
 * The part of [AppModel] that installs and undoes patches.
 *
 * @param mark remembers whether a game, by its key, has a patch that this app did not install.
 */
class PatchingModel internal constructor(
    private val service: PatchingService,
    private val state: MutableStateFlow<AppState>,
    private val scope: CoroutineScope,
    private val mark: (gameKey: String, patchId: String, isInstalled: Boolean) -> Unit,
) {
    private var work: Job? = null
    private var watch: Job? = null
    private var programDone: CompletableDeferred<Unit>? = null
    private var afterWarning: (() -> Unit)? = null

    /** The patch that [Patching] is about, or empty for one that is not in the list. */
    internal var patchId = ""
        private set

    /** Whether patches can be prepared for games that only GameNative can change. */
    internal val canPrepare get() = service.canPrepare

    private fun isOutOfReach(game: LibraryGame) = game.game.folder == null && !service.canPrepare

    /** To be called once when the app starts, before anything is installed. */
    fun start() {
        scope.launch {
            try {
                val failed = service.recover()
                state.update { it.copy(notRecovered = failed) }
                loadInstalled()
            } catch (e: PatchingException) {
                state.update { it.copy(installedUnknown = true) }
            }
        }
    }

    private suspend fun loadInstalled() {
        val installed = service.installed()
        state.update { it.copy(installed = installed) }
    }

    /** @param patch null for one that is not in the list. */
    fun chooseFile(
        game: LibraryGame,
        patch: Patch?,
    ) = unlessWarned(game, patch) { startChoosing(game, patch) }

    private fun startChoosing(
        game: LibraryGame,
        patch: Patch?,
    ) {
        patchId = patch?.id.orEmpty()
        val title = patch?.title ?: "Another patch"
        state.update { it.copy(patching = Patching(game, title, PatchingStep.ChoosingFile(), patch)) }
        browse(null)
    }

    fun browse(folder: String?) {
        val shown = (step as? PatchingStep.ChoosingFile)?.listing
        run(onProblem = { PatchingStep.ChoosingFile(shown, it) }) {
            PatchingStep.ChoosingFile(service.browse(folder))
        }
    }

    fun check(file: FileEntry) {
        val choosing = step as? PatchingStep.ChoosingFile ?: return
        val patching = state.value.patching ?: return
        if (isOutOfReach(patching.game)) return
        if (patchId.isEmpty()) state.update { it.copy(patching = it.patching?.copy(title = file.name)) }
        show(PatchingStep.Checking)
        run(onProblem = { choosing.copy(problem = it) }) {
            look(file, gameFolder)
        }
    }

    /** Every way to install a patch from the list goes through this. */
    private fun unlessWarned(
        game: LibraryGame,
        patch: Patch?,
        next: () -> Unit,
    ) {
        val warning = patch?.warning ?: return next()
        afterWarning = next
        begin(game, patch, PatchingStep.Warning(warning))
    }

    /** Only to be called when the user read the warning and wants to go on. */
    fun ignoreWarning() {
        if (step !is PatchingStep.Warning) return
        val next = afterWarning
        afterWarning = null
        next?.invoke()
    }

    /** Starts installing the [patch] in the way that asks the least of the user. */
    fun get(
        game: LibraryGame,
        patch: Patch,
    ) = unlessWarned(game, patch) {
        val page = patch.links.firstOrNull()?.url
        when {
            patch.downloadLink != null -> download(game, patch)
            isOutOfReach(game) -> useGameNative(game, patch)
            page == null -> startChoosing(game, patch)
            else -> begin(game, patch, PatchingStep.GettingFile(page))
        }
    }

    /** To be called when the user opens the page of the patch from one of the steps. */
    fun openedPage(link: String) {
        val patching = state.value.patching ?: return
        val patch = patching.patch ?: return
        if (isOutOfReach(patching.game)) return
        show(PatchingStep.GettingFile(link, opened = true))
        expectDownload(patching.game, patch)
    }

    /** To be called when the user has the file already. */
    fun chooseFile() {
        state.update { it.copy(patching = it.patching?.copy(step = PatchingStep.ChoosingFile())) }
        browse(null)
    }

    /** To be called when the user opens a page from where the [patch] can be downloaded. */
    fun expectDownload(
        game: LibraryGame,
        patch: Patch,
    ) {
        // Then the file is of no use to this app.
        if (isOutOfReach(game)) return
        val old = state.value.download
        val isSame = old?.game?.id == game.id && old.patch.id == patch.id
        // Starting again would miss a file that has just arrived.
        if (isSame && old.waiting) return
        watch?.cancel()
        state.update { it.copy(download = ExpectedDownload(game, patch, old?.file.takeIf { isSame })) }
        watch =
            scope.launch {
                try {
                    withTimeoutOrNull(DOWNLOAD_TIME) {
                        service.newDownloads().collect { file ->
                            state.update { it.copy(download = it.download?.copy(file = file)) }
                            // The user waits for it. Nothing is installed without asking.
                            if (step is PatchingStep.GettingFile) checkDownload()
                        }
                    }
                } catch (_: PatchingException) {
                    // The user can still choose the file.
                }
                state.update {
                    it.copy(
                        download =
                            it.download?.copy(waiting = false)?.takeIf { old ->
                                old.file != null
                            },
                    )
                }
            }
    }

    /** Shows what installing the downloaded file would change. */
    fun checkDownload() {
        val download = state.value.download ?: return
        val file = download.file ?: return
        if (isOutOfReach(download.game)) return
        val check = {
            begin(download.game, download.patch, PatchingStep.Checking)
            run(onProblem = { PatchingStep.ChoosingFile(problem = it) }) {
                checkOrBrowse(file, download.game.game.folder)
            }
        }
        // Who waits for the file has seen the warning.
        if (step is PatchingStep.GettingFile) check() else unlessWarned(download.game, download.patch, check)
    }

    /**
     * Downloads the patch from its [Patch.downloadLink]. Asks which file when there are several. When this app cannot
     * change the game, it then tells how GameNative can.
     */
    fun download(
        game: LibraryGame,
        patch: Patch,
    ) {
        val link = patch.downloadLink ?: return
        // It would find the file that this app saves.
        watch?.cancel()
        state.update { it.copy(download = null) }
        begin(game, patch, PatchingStep.ChoosingDownload(link))
        findFiles()
    }

    /** For a game that this app cannot change. */
    fun useGameNative(
        game: LibraryGame,
        patch: Patch,
    ) = begin(game, patch, PatchingStep.UsingGameNative())

    /** Also to try again. */
    fun findFiles() {
        val link = (step as? PatchingStep.ChoosingDownload)?.link ?: return
        val source = downloadSourceOf(link) ?: return
        val looking = PatchingStep.ChoosingDownload(link)
        show(looking)
        run(onProblem = { looking.copy(problem = it) }) {
            val files = service.findFiles(source)
            when (files.size) {
                0 -> throw PatchingException(PatchingProblem.NOTHING_TO_DOWNLOAD)
                1 -> fetch(files.single())
                else -> looking.copy(files = files)
            }
        }
    }

    fun download(file: DownloadableFile) {
        val choosing = step as? PatchingStep.ChoosingDownload ?: return
        run(onProblem = { choosing.copy(problem = it) }) { fetch(file) }
    }

    private suspend fun fetch(file: DownloadableFile): PatchingStep {
        val folder = gameFolder
        val byHand = folder == null && !service.canPrepare
        // The user will have to find it among all other downloads.
        val named = if (byHand) file.copy(name = "${shortTitle()} - ${file.name}") else file
        show(PatchingStep.Downloading(named.name, size = file.size))
        val saved =
            service.download(named) { received, size ->
                updateStep {
                    // There are thousands of these, and each one draws the screen again.
                    val isNews = it is PatchingStep.Downloading && (received - it.received >= NEWS || received == size)
                    if (isNews) it.copy(received = received, size = size) else it
                }
            }
        if (byHand) return PatchingStep.UsingGameNative(saved.name)
        show(PatchingStep.Checking)
        return checkOrBrowse(saved, folder)
    }

    private fun shortTitle() =
        state.value.patching
            ?.game
            ?.title
            .orEmpty()
            .take(MAX_TITLE)
            .trim()

    private suspend fun look(
        file: FileEntry,
        folder: String?,
    ): PatchingStep {
        if (folder == null) return prepare(file)
        val suggestion =
            try {
                service.suggest(file.path, folder)
            } catch (e: PatchingException) {
                val game = state.value.patching?.game
                if (e.problem != PatchingProblem.PROGRAM || game == null) throw e
                return PatchingStep.AskingProgram(file, service.inspectProgram(file.path, game.game))
            }
        return preview(PatchingStep.Previewing(file.path, suggestion), folder)
    }

    private suspend fun prepare(file: FileEntry): PatchingStep {
        val patching = state.value.patching ?: throw PatchingException(PatchingProblem.GAME_MISSING)
        show(PatchingStep.Preparing())
        val patch =
            service.prepare(file.path, patching.game.game, patchId, patching.title) { progress ->
                updateStep { if (it is PatchingStep.Preparing) it.copy(progress = progress) else it }
            }
        forgetDownload(file.path)
        return PatchingStep.InGameNative(patch)
    }

    /** Waits until the user has started the script in GameNative. It can fail and be started again. */
    private suspend fun followScript() {
        while (true) {
            delay(RESULT_PAUSE)
            val waiting = step as? PatchingStep.InGameNative ?: return
            val patch = service.prepared(waiting.patch.id) ?: return
            val next = resultOf(patch, waiting.undo)
            if (next != null) loadInstalled()
            show(next ?: waiting.copy(patch = patch))
        }
    }

    private fun resultOf(
        patch: PreparedPatch,
        undo: Boolean,
    ): PatchingStep? =
        when (patch.status) {
            PreparedStatus.UNDONE -> {
                PatchingStep.Finished("The original files are back.").takeIf { undo }
            }

            PreparedStatus.INSTALLED -> {
                installed.takeIf { !undo }
            }

            PreparedStatus.ONLY_ADDED -> {
                installed
                    .copy("The patch is installed, but it only added files. If the game looks the same, see its page.")
                    .takeIf { !undo }
            }

            PreparedStatus.UNCERTAIN -> {
                installed
                    .copy("The program of the patch reported a problem. Start the game to see if the patch works.")
                    .takeIf { !undo }
            }

            else -> {
                null
            }
        }

    private suspend fun checkOrBrowse(
        file: FileEntry,
        folder: String?,
    ): PatchingStep =
        try {
            look(file, folder)
        } catch (e: PatchingException) {
            PatchingStep.ChoosingFile(service.browse(null), e)
        }

    private fun begin(
        game: LibraryGame,
        patch: Patch,
        step: PatchingStep,
    ) {
        patchId = patch.id
        state.update { it.copy(patching = Patching(game, patch.title, step, patch)) }
    }

    /** It was another file. The right one may still come. */
    fun dismissDownload() =
        state.update { old ->
            old.copy(download = old.download?.copy(file = null)?.takeIf { it.waiting })
        }

    private fun forgetDownload(file: String) {
        if (state.value.download
                ?.file
                ?.path != file
        ) {
            return
        }
        watch?.cancel()
        state.update { it.copy(download = null) }
    }

    fun choosePlace(inArchive: Boolean) {
        (step as? PatchingStep.Previewing)?.let { show(PatchingStep.ChoosingPlace(it, inArchive)) }
    }

    fun place(folder: String) {
        val choosing = step as? PatchingStep.ChoosingPlace ?: return
        val old = choosing.from.place
        val place = if (choosing.inArchive) old.copy(archiveFolder = folder) else old.copy(gameFolder = folder)
        val next = choosing.from.copy(place = place, preview = null, problem = null)
        val game = gameFolder ?: return
        show(next)
        run(onProblem = { next.copy(problem = it) }) { preview(next, game) }
    }

    private suspend fun preview(
        step: PatchingStep.Previewing,
        gameFolder: String,
    ): PatchingStep =
        try {
            step.copy(preview = service.preview(step.file, gameFolder, step.place))
        } catch (e: PatchingException) {
            // Another folder may work.
            step.copy(problem = e)
        }

    fun install() {
        val previewing = step as? PatchingStep.Previewing ?: return
        val preview = previewing.preview ?: return
        val patching = state.value.patching ?: return
        show(PatchingStep.Installing())
        work =
            scope.launch {
                val next =
                    try {
                        service.install(preview, patching.game.game.key, patchId, patching.title) { progress ->
                            updateStep { if (it is PatchingStep.Installing) it.copy(progress = progress) else it }
                        }
                        forgetDownload(previewing.file)
                        loadInstalled()
                        finished(preview)
                    } catch (_: CancellationException) {
                        previewing
                    } catch (e: PatchingException) {
                        foundInstalled(e) ?: previewing.copy(preview = null, problem = e)
                    }
                show(next)
            }
    }

    /** Null when the [problem] is another one than that the game has the patch already. */
    private fun foundInstalled(problem: PatchingException): PatchingStep? {
        val patching = state.value.patching
        if (problem.problem != PatchingProblem.ALREADY_THERE || patching == null) return null
        if (patchId.isNotEmpty()) mark(patching.game.game.key, patchId, true)
        return alreadyThere
    }

    /** Only to be called when the user agreed to start the program. */
    fun runProgram() {
        val asking = step as? PatchingStep.AskingProgram ?: return
        val patching = state.value.patching ?: return
        val done = CompletableDeferred<Unit>().also { programDone = it }
        show(PatchingStep.RunningProgram(asking.info.gameFolder))
        work =
            scope.launch {
                val next =
                    try {
                        val result =
                            service.runProgram(
                                asking.file.path,
                                patching.game.game,
                                patchId,
                                patching.title,
                                onStep = { now ->
                                    updateStep { if (it is PatchingStep.RunningProgram) it.copy(now = now) else it }
                                },
                                confirmDone = done::await,
                            )
                        if (result != null) forgetDownload(asking.file.path)
                        loadInstalled()
                        finished(result)
                    } catch (_: CancellationException) {
                        asking
                    } catch (e: PatchingException) {
                        asking.copy(problem = e)
                    }
                show(next)
            }
    }

    /** The user says that the installer, which has ended, did not leave anything else running. */
    fun confirmProgramDone() {
        programDone?.complete(Unit)
    }

    /** Only works while the game is backed up. */
    fun cancelProgram() {
        val now = (step as? PatchingStep.RunningProgram)?.now
        if (now is ProgramStep.BackingUp) work?.cancel()
    }

    /** The screen changes once the game is back as it was. */
    fun cancelInstall() {
        updateStep { if (it is PatchingStep.Installing) it.copy(cancelling = true) else it }
        if (step is PatchingStep.Installing) work?.cancel()
    }

    fun askUndo(
        game: LibraryGame,
        patch: InstalledPatchInfo,
    ) = state.update { it.copy(patching = Patching(game, patch.title, PatchingStep.AskingUndo(patch))) }

    fun undo() {
        val asking = step as? PatchingStep.AskingUndo ?: return
        show(PatchingStep.Undoing)
        run(onProblem = { asking.copy(problem = it) }) {
            try {
                when (val answer = service.undo(asking.patch.id, asking.answer is UndoAnswer.Changed)) {
                    UndoAnswer.Done -> {
                        mark(asking.patch.gameKey, asking.patch.patchId, false)
                        PatchingStep.Finished("The original files are back.")
                    }

                    is UndoAnswer.InGameNative -> {
                        PatchingStep.InGameNative(answer.patch, undo = true)
                    }

                    else -> {
                        asking.copy(answer = answer, problem = null)
                    }
                }
            } finally {
                loadInstalled()
            }
        }
    }

    /** Goes one step back, unless files are being changed. */
    internal fun back() {
        val now = step
        when {
            now == null || now.isBusy -> Unit
            now is PatchingStep.ChoosingPlace -> show(now.from)
            else -> leave()
        }
    }

    /** Returns false when files are being changed or downloaded. */
    internal fun close(): Boolean {
        val now = step
        if (now?.isBusy == true || now is PatchingStep.Downloading) return false
        leave()
        return true
    }

    private fun leave() {
        work?.cancel()
        state.update { it.copy(patching = null) }
    }

    /** Stops an install or download, or waits for an undo, so that the app can be closed. */
    suspend fun finish() {
        cancelInstall()
        // An installer may stay open for long. The next start then finds out what it changed.
        if (step?.isBusy != true || step is PatchingStep.RunningProgram) work?.cancel()
        work?.join()
    }

    private val step get() = state.value.patching?.step

    private val gameFolder get() =
        state.value.patching
            ?.game
            ?.game
            ?.folder

    private fun show(step: PatchingStep) = updateStep { step }

    private fun updateStep(change: (PatchingStep) -> PatchingStep) =
        state.update { old -> old.copy(patching = old.patching?.let { it.copy(step = change(it.step)) }) }

    private fun run(
        onProblem: (PatchingException) -> PatchingStep,
        next: suspend () -> PatchingStep,
    ) {
        work?.cancel()
        work =
            scope.launch {
                show(
                    try {
                        next()
                    } catch (e: PatchingException) {
                        foundInstalled(e) ?: onProblem(e)
                    },
                )
                try {
                    if (step is PatchingStep.InGameNative) followScript()
                } catch (_: PatchingException) {
                    // The list of patches shows the result the next time.
                }
            }
    }
}
