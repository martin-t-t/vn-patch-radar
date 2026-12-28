package io.github.martintt.vnpatchradar.ui

import io.github.martintt.vnpatchradar.core.Completeness
import io.github.martintt.vnpatchradar.core.DetectionResult
import io.github.martintt.vnpatchradar.core.EditionMatch
import io.github.martintt.vnpatchradar.core.InstalledGame
import io.github.martintt.vnpatchradar.core.Patch
import io.github.martintt.vnpatchradar.core.PatchLink
import io.github.martintt.vnpatchradar.core.PatchResult
import io.github.martintt.vnpatchradar.core.PatchSource
import io.github.martintt.vnpatchradar.core.PatchTarget
import io.github.martintt.vnpatchradar.core.PatchType
import io.github.martintt.vnpatchradar.core.Store
import io.github.martintt.vnpatchradar.core.TypeBasis
import io.github.martintt.vnpatchradar.core.VisualNovel
import io.github.martintt.vnpatchradar.core.download.DownloadSource
import io.github.martintt.vnpatchradar.core.download.DownloadableFile
import io.github.martintt.vnpatchradar.core.identify.Identification
import io.github.martintt.vnpatchradar.core.identify.IdentificationResult
import io.github.martintt.vnpatchradar.core.identify.StoreRelease
import io.github.martintt.vnpatchradar.core.match.ManualMatch
import io.github.martintt.vnpatchradar.core.match.MatchStore
import io.github.martintt.vnpatchradar.core.settings.Settings
import io.github.martintt.vnpatchradar.core.settings.SettingsStore
import io.github.martintt.vnpatchradar.core.vndb.VisualNovelSearchResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch

internal fun patch(
    id: String,
    type: PatchType = PatchType.LANGUAGE,
    languages: Set<String> = setOf("fr"),
    adult: Boolean = false,
    machineTranslated: Boolean = false,
    released: String? = "2020-01-02",
    title: String = "Patch $id",
    link: String = "https://example.org/$id",
    notes: String = "Notes of $id",
) = Patch(
    id = id,
    title = title,
    released = released,
    languages = languages,
    machineTranslated = machineTranslated,
    type = type,
    typeBasis = TypeBasis.INFERRED,
    editionMatch = EditionMatch.FOR_INSTALLED,
    completeness = Completeness.COMPLETE,
    official = false,
    adult = adult,
    platforms = setOf("win"),
    notes = notes,
    links = listOf(PatchLink("Official website", link), PatchLink("VNDB", "https://vndb.org/$id")),
    source = "VNDB",
)

/** Three visual novels, one other game, and patches for the first two novels. */
internal class FakeWorld {
    val games =
        listOf("Alpha", "Beta", "Gamma", "Racing").mapIndexed {
            i,
            name,
            ->
            InstalledGame(Store.STEAM, "${i + 1}", name, folder = "/games/$name".takeIf { name != "Gamma" })
        }
    var detected = DetectionResult(games)
    val matches = mutableMapOf<String, ManualMatch>()
    var identify: suspend (List<InstalledGame>) -> IdentificationResult = { found ->
        IdentificationResult(found.map(::identifyByName), problem = null)
    }
    val searches = mutableListOf<String>()
    var search: (String) -> List<VisualNovelSearchResult> = {
        listOf(
            VisualNovelSearchResult(VisualNovel("v90", "Racing Hearts"), "\u604b", "2011"),
            VisualNovelSearchResult(VisualNovel("v91", "Racing Hearts 2"), null, null),
        )
    }
    var patches =
        mapOf(
            "Beta" to
                listOf(
                    patch("r10"),
                    patch("r11", languages = setOf("de")),
                    patch("r12", PatchType.RESTORATION, setOf("en"), adult = true),
                    patch("r13", PatchType.OTHER, setOf("en")),
                ),
            "Alpha" to listOf(patch("r20", languages = setOf("de"))),
            "Racing Hearts" to listOf(patch("r30")),
        )
    var patchProblem: Exception? = null
    var saved: Settings? = null
    val opened = mutableListOf<String>()
    var patching: FakePatching? = null
    var updater: FakeUpdater? = null

    private fun identifyByName(game: InstalledGame): Identification {
        val novel = VisualNovel("v${game.storeId ?: 80}", game.title)
        return when (val match = matches[game.key]) {
            is ManualMatch.Linked -> {
                Identification.Matched(game, match.visualNovel, emptyList())
            }

            ManualMatch.NotVisualNovel -> {
                Identification.Hidden(game)
            }

            null -> {
                if (game.title == "Racing" || game.store != Store.STEAM) {
                    Identification.Unidentified(game)
                } else {
                    val release =
                        StoreRelease("r${game.storeId}", "${game.title} Steam", setOf("en"), false, listOf(novel))
                    Identification.Identified(game, listOf(release))
                }
            }
        }
    }

    fun model(scope: CoroutineScope) =
        AppModel(
            detector = { detected },
            identify = { identify(it) },
            searchVisualNovels = { text ->
                searches += text
                search(text)
            },
            matchStore =
                object : MatchStore {
                    override fun load() = matches

                    override fun save(
                        game: InstalledGame,
                        match: ManualMatch,
                    ) {
                        matches[game.key] = match
                    }

                    override fun remove(game: InstalledGame) {
                        matches -= game.key
                    }
                },
            patchSource =
                object : PatchSource {
                    override val name = "Fake"

                    override suspend fun findPatches(targets: List<PatchTarget>) =
                        PatchResult(targets.associateWith { patches[it.visualNovel.title].orEmpty() }, patchProblem)
                },
            settingsStore =
                object : SettingsStore {
                    override fun load() = saved ?: Settings(setOf("fr"))

                    override fun save(settings: Settings) {
                        saved = settings
                    }
                },
            scope = scope,
            patchingService = patching,
            updater = updater,
        )
}

internal class FakeUpdater : AppUpdater {
    override val version = "0.2.0"
    override val page = "https://example.org/releases"
    var newer: String? = "0.3.0"
    var whileDownloading: suspend () -> Unit = {}
    var restarts = 0

    override suspend fun findNewer() = newer

    override suspend fun download(onProgress: (Float) -> Unit) {
        onProgress(0.5f)
        whileDownloading()
    }

    override var opensAgain = true
    var whileRestarting: suspend () -> Unit = {}

    override suspend fun restart() {
        restarts++
        whileRestarting()
    }
}

/** Has one patch file in the downloads, and one that does not work. */
internal class FakePatching : PatchingService {
    val installs = mutableListOf<InstalledPatchInfo>()
    val browsed = mutableListOf<String?>()
    val places = mutableListOf<PatchPlace>()
    var notRecovered = emptyList<String>()
    var isCertain = true
    var files = listOf("Data/script.xp3") to listOf("fr/font.ttf")
    var previewProblem: PatchingProblem? = null
    var onlineFiles = listOf(DownloadableFile("french.zip", "https://example.org/french.zip", 2_000_000))
    var downloadProblem: PatchingProblem? = null
    var whileDownloading: suspend ((Long, Long?) -> Unit) -> Unit = {}
    val downloads = MutableSharedFlow<FileEntry>(extraBufferCapacity = 5)
    var watches = 0

    /** What happens during the install, and the undo. */
    var whileInstalling: suspend ((Float) -> Unit) -> Unit = {}
    var undoAnswer: (leaveChanged: Boolean) -> UndoAnswer = { UndoAnswer.Done }

    override suspend fun recover() = notRecovered

    override suspend fun installed() = installs.toList()

    override suspend fun browse(folder: String?): FolderListing {
        browsed += folder
        return if (folder == null) {
            FolderListing(
                "Downloads",
                "/home",
                listOf(
                    FileEntry("french.zip", "/home/Downloads/french.zip", false, 12_345_678, "2026-12-20"),
                    FileEntry("broken.rar", "/home/Downloads/broken.rar", false, 10, "2026-12-19"),
                    FileEntry("Setup.exe", "/home/Downloads/Setup.exe", false, 5_000_000, "2026-12-18"),
                    FileEntry("old", "/home/Downloads/old", true),
                ),
            )
        } else {
            FolderListing(folder, null, emptyList())
        }
    }

    override suspend fun findFiles(source: DownloadSource): List<DownloadableFile> {
        downloadProblem?.let { throw PatchingException(it) }
        return onlineFiles
    }

    override suspend fun download(
        file: DownloadableFile,
        onProgress: (Long, Long?) -> Unit,
    ): FileEntry {
        whileDownloading(onProgress)
        return FileEntry(file.name, "/home/Downloads/${file.name}", false, file.size ?: 0)
    }

    override fun newDownloads() = downloads.onStart { watches++ }

    override suspend fun suggest(
        file: String,
        gameFolder: String,
    ): PlaceSuggestion {
        if (file.endsWith("rar")) throw PatchingException(PatchingProblem.RAR)
        if (file.endsWith("exe") || programInArchive != null) throw PatchingException(PatchingProblem.PROGRAM)
        return PlaceSuggestion(PatchPlace("patch"), isCertain, listOf("patch", "extras"), listOf("Data", "Save"))
    }

    override suspend fun preview(
        file: String,
        gameFolder: String,
        place: PatchPlace,
    ): PatchPreview {
        places += place
        previewProblem?.let { throw PatchingException(it, "x") }
        return PatchPreview(files.second, files.first, skipped = 2)
    }

    override suspend fun install(
        preview: PatchPreview,
        gameKey: String,
        patchId: String,
        title: String,
        onProgress: (Float) -> Unit,
    ) {
        whileInstalling(onProgress)
        installs += InstalledPatchInfo(installs.size + 1, gameKey, patchId, title)
    }

    override var canPrepare = false
    var prepareProblem: PatchingProblem? = null

    /** What the scripts in GameNative do. */
    var status = PreparedStatus.WAITING

    override suspend fun prepare(
        file: String,
        game: InstalledGame,
        patchId: String,
        title: String,
        onProgress: (Float) -> Unit,
    ): PreparedPatch {
        onProgress(0.5f)
        prepareProblem?.let { throw PatchingException(it) }
        val program = "Setup.exe".takeIf { file.endsWith("exe") }
        return PreparedPatch(1, listOf("VN Patches", "1-Gamma"), program)
    }

    override suspend fun prepared(id: Int) = PreparedPatch(id, listOf("VN Patches", "1-Gamma"), status = status)

    var programProblem: PatchingProblem? = null
    var programInArchive: String? = null
    var whileBackingUp: suspend () -> Unit = {}
    var whileRunning: suspend () -> Unit = {}
    var programResult: ProgramResult? = ProgramResult(added = 3, replaced = 2, removed = 0)

    override suspend fun inspectProgram(
        file: String,
        game: InstalledGame,
    ): ProgramInfo {
        programProblem?.let { throw PatchingException(it) }
        return ProgramInfo("Z:\\games\\${game.title}", 1_500_000_000, programInArchive)
    }

    override suspend fun runProgram(
        file: String,
        game: InstalledGame,
        patchId: String,
        title: String,
        onStep: (ProgramStep) -> Unit,
        confirmDone: suspend () -> Unit,
    ): ProgramResult? {
        onStep(ProgramStep.BackingUp(0.5f))
        whileBackingUp()
        onStep(ProgramStep.Running)
        coroutineScope {
            val running =
                launch {
                    whileRunning()
                    onStep(ProgramStep.Ended)
                }
            confirmDone()
            running.cancelAndJoin()
        }
        if (programResult != null) installs += InstalledPatchInfo(installs.size + 1, game.key, patchId, title)
        return programResult
    }

    override suspend fun undo(
        id: Int,
        leaveChanged: Boolean,
    ): UndoAnswer =
        undoAnswer(leaveChanged).also {
            if (it ==
                UndoAnswer.Done
            ) {
                installs.removeAll { patch -> patch.id == id }
            }
        }
}
