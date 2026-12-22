package io.github.martintt.vnpatchradar.ui

import io.github.martintt.vnpatchradar.core.DetectionProblem
import io.github.martintt.vnpatchradar.core.DetectionResult
import io.github.martintt.vnpatchradar.core.InstalledGame
import io.github.martintt.vnpatchradar.core.Store
import io.github.martintt.vnpatchradar.core.VisualNovel
import io.github.martintt.vnpatchradar.core.identify.Identification
import io.github.martintt.vnpatchradar.core.identify.IdentificationResult
import io.github.martintt.vnpatchradar.core.identify.StoreRelease
import io.github.martintt.vnpatchradar.core.settings.Settings
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AppModelTest {
    private val world = FakeWorld()

    @Test
    fun findsGamesAndPatches() =
        runTest {
            val model = world.model(this)
            model.scan()
            assertEquals(true, model.state.value.scanning)
            testScheduler.advanceUntilIdle()

            val state = model.state.value
            assertEquals(false, state.scanning)
            assertEquals(listOf("Alpha", "Beta", "Gamma"), state.library.map { it.title })
            assertEquals(listOf(1, 4, 0), state.library.map { it.patches?.size })
            assertEquals(listOf("Racing"), state.unidentified.map { it.title })
        }

    @Test
    fun sortsAndFilters() =
        runTest {
            val model = world.model(this)
            model.scan()
            testScheduler.advanceUntilIdle()
            val state = model.state.value

            fun titles(
                search: String = "",
                only: Boolean = false,
                sort: SortOrder = SortOrder.TITLE,
            ) = libraryItems(state, search, only, sort).map { it.game.title }

            assertEquals(listOf("Alpha", "Beta", "Gamma"), titles())
            assertEquals(listOf("Beta", "Alpha", "Gamma"), titles(sort = SortOrder.YOUR_LANGUAGES))
            assertEquals(listOf("Beta"), titles(only = true))
            assertEquals(listOf("Gamma"), titles(search = " gam"))
        }

    @Test
    fun keepsGamesThatCouldNotBeChecked() =
        runTest {
            world.identify =
                { games -> IdentificationResult(games.map { Identification.NotChecked(it) }, problem = null) }
            val model = world.model(this)
            model.scan()
            testScheduler.advanceUntilIdle()

            assertEquals(4, model.state.value.notChecked.size)
            assertEquals(emptyList(), model.state.value.library)
        }

    @Test
    fun survivesUnexpectedErrors() =
        runTest {
            world.identify = { error("broken") }
            world.detected = DetectionResult(world.games, listOf(DetectionProblem.LibraryNotFound("D:")))
            val model = world.model(this)
            model.scan()
            testScheduler.advanceUntilIdle()

            assertEquals(false, model.state.value.scanning)
            assertEquals(2, problemMessages(model.state.value).size)

            world.identify = FakeWorld().identify
            model.scan()
            testScheduler.advanceUntilIdle()
            assertNull(model.state.value.lookupProblem)
        }

    @Test
    fun restartsWhenTheFolderChanges() =
        runTest {
            val model = world.model(this)
            model.scan()
            world.detected = DetectionResult(world.games.take(1))
            model.scan(restart = true)
            testScheduler.advanceUntilIdle()

            assertEquals(false, model.state.value.scanning)
            assertEquals(
                listOf("Alpha"),
                model.state.value.library
                    .map { it.title },
            )
        }

    @Test
    fun avoidsNamesWithReplacedCharacters() =
        runTest {
            world.detected = DetectionResult(listOf(InstalledGame(Store.STEAM, "9", "Fate_stay night")))
            world.identify = { games ->
                val novel = VisualNovel("v11", "Fate/stay night")
                val release = StoreRelease("r1", "Fate/stay night", setOf("en"), false, listOf(novel))
                IdentificationResult(games.map { Identification.Identified(it, listOf(release)) }, problem = null)
            }
            val model = world.model(this)
            model.scan()
            testScheduler.advanceUntilIdle()

            assertEquals(
                "Fate/stay night",
                model.state.value.library
                    .single()
                    .title,
            )
        }

    @Test
    fun aMatchIsOnlyMadeWhenChosen() =
        runTest {
            val model = world.model(this)
            model.scan()
            testScheduler.advanceUntilIdle()
            model.startMatching(world.games.last())
            testScheduler.advanceUntilIdle()

            // Even though a title fits.
            assertEquals(listOf("Racing"), world.searches)
            assertEquals(
                2,
                model.state.value.matching
                    ?.results
                    ?.size,
            )
            assertEquals(emptyMap(), world.matches)
            assertEquals(true, model.back())
            assertEquals(
                listOf("Racing"),
                model.state.value.unidentified
                    .map { it.title },
            )

            model.startMatching(world.games.last())
            model.link(VisualNovel("v90", "Racing Hearts"))
            // At once, before the scan has done anything.
            assertEquals("STEAM/id/4/v90", model.state.value.selectedId)
            assertEquals(emptyList(), model.state.value.unidentified)
            testScheduler.advanceUntilIdle()
            val matched =
                model.state.value.library
                    .single { it.matchedByHand }
            assertEquals("STEAM/id/4/v90", matched.id)
            assertEquals(listOf("r30"), matched.patches?.map { it.id })
        }

    @Test
    fun aLateAnswerDoesNotReopenTheSearch() =
        runTest {
            val model = world.model(this)
            model.startMatching(world.games.last())
            model.back()
            testScheduler.advanceUntilIdle()

            assertEquals(null, model.state.value.matching)
        }

    @Test
    fun searchesWithoutReplacedCharacters() =
        runTest {
            val model = world.model(this)
            model.startMatching(InstalledGame(Store.GOG, null, "Fate_stay night"))
            testScheduler.advanceUntilIdle()

            assertEquals(listOf("Fate stay night"), world.searches)
        }

    @Test
    fun savesSettings() =
        runTest {
            val model = world.model(this)
            model.changeSettings { it.copy(showAdult = true) }

            assertEquals(Settings(setOf("fr"), showAdult = true), world.saved)
            assertEquals(world.saved, model.state.value.settings)
        }

    @Test
    fun goesBackStepByStep() =
        runTest {
            val model = world.model(this)
            model.open("a")
            assertEquals(true, model.back())
            assertEquals(false, model.state.value.detailsOpen)
            assertEquals("a", model.state.value.selectedId)
            assertEquals(false, model.back())

            model.showNext(-1)
            assertEquals(Section.SETTINGS, model.state.value.section)
            assertEquals(true, model.back())
            assertEquals(Section.LIBRARY, model.state.value.section)
        }
}
