package io.github.martintt.vnpatchradar.ui

import io.github.martintt.vnpatchradar.core.Patch
import io.github.martintt.vnpatchradar.core.download.DownloadableFile
import io.github.martintt.vnpatchradar.core.download.downloadSourceOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.hours

/** After this, a new file probably has nothing to do with the page that was opened. */
private val DOWNLOAD_TIME = 1.hours

/** The part of [AppModel] that installs and undoes patches. */
class PatchingModel internal constructor(
    private val service: PatchingService,
    private val state: MutableStateFlow<AppState>,
    private val scope: CoroutineScope,
) {
    private var work: Job? = null
    private var watch: Job? = null

    /** The patch that [Patching] is about, or empty for one that is not in the list. */
    internal var patchId = ""
        private set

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
    ) {
        patchId = patch?.id.orEmpty()
        val title = patch?.title ?: "Another patch"
        state.update { it.copy(patching = Patching(game, title, PatchingStep.ChoosingFile())) }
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
        val folder = gameFolder ?: return
        if (patchId.isEmpty()) state.update { it.copy(patching = it.patching?.copy(title = file.name)) }
        show(PatchingStep.Checking)
        run(onProblem = { choosing.copy(problem = it) }) {
            val suggestion = service.suggest(file.path, folder)
            preview(PatchingStep.Previewing(file.path, suggestion), folder)
        }
    }

    /** To be called when the user opens a page from where the [patch] can be downloaded. */
    fun expectDownload(
        game: LibraryGame,
        patch: Patch,
    ) {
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
        val folder = download.game.game.folder ?: return
        begin(download.game, download.patch, PatchingStep.Checking)
        run(onProblem = { PatchingStep.ChoosingFile(problem = it) }) { checkOrBrowse(file, folder) }
    }

    /** Downloads the patch from its [Patch.downloadLink]. Asks which file when there are several. */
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
        val folder = gameFolder ?: throw PatchingException(PatchingProblem.GAME_MISSING)
        show(PatchingStep.Downloading(file.name, size = file.size))
        val saved =
            service.download(file) { received, size ->
                updateStep { if (it is PatchingStep.Downloading) it.copy(received = received, size = size) else it }
            }
        show(PatchingStep.Checking)
        return checkOrBrowse(saved, folder)
    }

    private suspend fun checkOrBrowse(
        file: FileEntry,
        folder: String,
    ): PatchingStep =
        try {
            preview(PatchingStep.Previewing(file.path, service.suggest(file.path, folder)), folder)
        } catch (e: PatchingException) {
            PatchingStep.ChoosingFile(service.browse(null), e)
        }

    private fun begin(
        game: LibraryGame,
        patch: Patch,
        step: PatchingStep,
    ) {
        patchId = patch.id
        state.update { it.copy(patching = Patching(game, patch.title, step)) }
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
                        PatchingStep.Finished("The patch is installed. Start the game to see if it works.")
                    } catch (_: CancellationException) {
                        previewing
                    } catch (e: PatchingException) {
                        previewing.copy(preview = null, problem = e)
                    }
                show(next)
            }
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
                    UndoAnswer.Done -> PatchingStep.Finished("The patch is undone, and the original files are back.")
                    else -> asking.copy(answer = answer, problem = null)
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
        if (step?.isBusy != true) work?.cancel()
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
                        onProblem(e)
                    },
                )
            }
    }
}
