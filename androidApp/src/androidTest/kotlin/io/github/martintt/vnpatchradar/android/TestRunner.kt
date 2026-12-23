package io.github.martintt.vnpatchradar.android

import android.app.Application
import android.content.Context
import androidx.test.runner.AndroidJUnitRunner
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
import io.github.martintt.vnpatchradar.core.match.ManualMatch
import io.github.martintt.vnpatchradar.core.match.MatchStore
import io.github.martintt.vnpatchradar.core.settings.Settings
import io.github.martintt.vnpatchradar.core.settings.SettingsStore
import io.github.martintt.vnpatchradar.ui.AppModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers

/** Runs the app with made-up games. */
class TestRunner : AndroidJUnitRunner() {
    override fun newApplication(
        loader: ClassLoader,
        className: String,
        context: Context,
    ): Application = super.newApplication(loader, TestApplication::class.java.name, context)
}

/** Has the visual novels Alpha and Beta, each with one French patch. */
class TestApplication : PatchRadarApplication() {
    override var model = newModel()
        private set

    /** Forgets the selection and settings of the test before. */
    fun reset() {
        model = newModel()
    }

    private fun newModel() =
        AppModel(
            detector = { DetectionResult(NOVELS.map { InstalledGame(Store.STEAM, it.vndbId.drop(1), it.title) }) },
            identify = { games ->
                IdentificationResult(games.zip(NOVELS, ::identified), problem = null)
            },
            searchVisualNovels = { emptyList() },
            matchStore = NoMatches,
            patchSource = OnePatchEach,
            settingsStore = FrenchSettings,
            scope = CoroutineScope(Dispatchers.Main),
        )

    private fun identified(
        game: InstalledGame,
        novel: VisualNovel,
    ) = Identification.Identified(
        game,
        listOf(StoreRelease("r${game.storeId}", game.title, setOf("en"), false, listOf(novel))),
    )

    private object NoMatches : MatchStore {
        override fun load() = emptyMap<String, ManualMatch>()

        override fun save(
            game: InstalledGame,
            match: ManualMatch,
        ) = Unit

        override fun remove(game: InstalledGame) = Unit
    }

    private object FrenchSettings : SettingsStore {
        override fun load() = Settings(setOf("fr"))

        override fun save(settings: Settings) = Unit
    }

    private object OnePatchEach : PatchSource {
        override val name = "Test"

        override suspend fun findPatches(targets: List<PatchTarget>) =
            PatchResult(targets.associateWith { listOf(patchOf(it.visualNovel.title)) }, null)

        private fun patchOf(title: String) =
            Patch(
                id = title,
                title = "Patch for $title",
                released = "2020-01-02",
                languages = setOf("fr"),
                machineTranslated = false,
                // Only these show their title.
                type = PatchType.OTHER,
                typeBasis = TypeBasis.STATED,
                editionMatch = EditionMatch.FOR_INSTALLED,
                completeness = Completeness.COMPLETE,
                official = false,
                adult = false,
                platforms = setOf("win"),
                notes = null,
                links = listOf(PatchLink("VNDB", "https://vndb.org/v1")),
                source = "Test",
            )
    }

    private companion object {
        val NOVELS = listOf(VisualNovel("v1", "Alpha"), VisualNovel("v2", "Beta"))
    }
}
