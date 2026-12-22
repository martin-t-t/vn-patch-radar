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
import io.github.martintt.vnpatchradar.core.identify.Identification
import io.github.martintt.vnpatchradar.core.identify.IdentificationResult
import io.github.martintt.vnpatchradar.core.identify.StoreRelease
import io.github.martintt.vnpatchradar.core.settings.Settings
import io.github.martintt.vnpatchradar.core.settings.SettingsStore
import kotlinx.coroutines.CoroutineScope

internal fun patch(
    id: String,
    type: PatchType = PatchType.LANGUAGE,
    languages: Set<String> = setOf("fr"),
    adult: Boolean = false,
    machineTranslated: Boolean = false,
    released: String? = "2020-01-02",
    title: String = "Patch $id",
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
    notes = "Notes of $id",
    links = listOf(PatchLink("Official website", "https://example.org/$id"), PatchLink("VNDB", "https://vndb.org/$id")),
    source = "VNDB",
)

/** Three visual novels, one other game, and patches for the first two novels. */
internal class FakeWorld {
    val games =
        listOf("Alpha", "Beta", "Gamma", "Racing").mapIndexed {
            i,
            name,
            ->
            InstalledGame(Store.STEAM, "${i + 1}", name)
        }
    var detected = DetectionResult(games)
    var identify: (List<InstalledGame>) -> IdentificationResult = { found ->
        IdentificationResult(
            found.map { game ->
                if (game.title == "Racing") {
                    Identification.Unidentified(game)
                } else {
                    val novel = VisualNovel("v${game.storeId}", game.title)
                    Identification.Identified(
                        game,
                        listOf(
                            StoreRelease("r${game.storeId}", "${game.title} Steam", setOf("en"), false, listOf(novel)),
                        ),
                    )
                }
            },
            problem = null,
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
        )
    var patchProblem: Exception? = null
    var saved: Settings? = null
    val opened = mutableListOf<String>()

    fun model(scope: CoroutineScope) =
        AppModel(
            detector = { detected },
            identify = { identify(it) },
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
        )
}
