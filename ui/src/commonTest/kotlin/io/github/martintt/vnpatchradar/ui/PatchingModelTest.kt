package io.github.martintt.vnpatchradar.ui

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PatchingModelTest {
    private val service = FakePatching()
    private val world = FakeWorld().also { it.patching = service }

    @Test
    fun showsProgressAndCancels() =
        test { model, patching ->
            val restored = CompletableDeferred<Unit>()
            service.whileInstalling = { onProgress ->
                onProgress(0.5f)
                try {
                    awaitCancellation()
                } finally {
                    withContext(NonCancellable) { restored.await() }
                }
            }
            openPreview(model)
            patching.install()
            testScheduler.advanceUntilIdle()
            assertEquals(PatchingStep.Installing(0.5f), model.step)

            // Nothing else can leave this screen.
            assertTrue(model.back())
            model.show(Section.SETTINGS)
            assertEquals(Section.LIBRARY, model.state.value.section)
            assertEquals(PatchingStep.Installing(0.5f), model.step)

            patching.cancelInstall()
            testScheduler.advanceUntilIdle()
            assertEquals(PatchingStep.Installing(0.5f, cancelling = true), model.step)
            restored.complete(Unit)
            testScheduler.advanceUntilIdle()
            assertIs<PatchingStep.Previewing>(model.step)
            assertEquals(emptyList(), model.state.value.installed)
        }

    @Test
    fun closingTheAppStopsAnInstall() =
        test { model, patching ->
            service.whileInstalling = { awaitCancellation() }
            openPreview(model)
            patching.install()
            testScheduler.advanceUntilIdle()
            val closing = launch { patching.finish() }
            testScheduler.advanceUntilIdle()
            assertTrue(closing.isCompleted)
            assertIs<PatchingStep.Previewing>(model.step)
        }

    @Test
    fun saysWhenAnInstallFails() =
        test { model, patching ->
            service.whileInstalling = { throw PatchingException(PatchingProblem.NO_SPACE, "5 MB") }
            openPreview(model)
            patching.install()
            testScheduler.advanceUntilIdle()
            val step = assertIs<PatchingStep.Previewing>(model.step)
            assertNull(step.preview)
            assertEquals("There is not enough free space. Free up 5 MB, then try again.", messageFor(step.problem!!))
        }

    @Test
    fun undoAsksAboutChangedFiles() =
        test { model, patching ->
            service.installs += InstalledPatchInfo(1, "key", "r1", "French")
            service.undoAnswer = { if (it) UndoAnswer.Done else UndoAnswer.Changed(listOf("a")) }
            patching.askUndo(game(model), service.installs.single())
            patching.undo()
            testScheduler.advanceUntilIdle()
            assertEquals(UndoAnswer.Changed(listOf("a")), assertIs<PatchingStep.AskingUndo>(model.step).answer)
            patching.undo()
            testScheduler.advanceUntilIdle()
            assertIs<PatchingStep.Finished>(model.step)
            assertEquals(emptyList(), model.state.value.installed)
        }

    @Test
    fun undoStopsWhenAnotherPatchLiesOver() =
        test { model, patching ->
            service.installs += InstalledPatchInfo(1, "key", "r1", "French")
            service.undoAnswer = { UndoAnswer.Covered(listOf("Fix")) }
            patching.askUndo(game(model), service.installs.single())
            patching.undo()
            testScheduler.advanceUntilIdle()
            assertIs<UndoAnswer.Covered>(assertIs<PatchingStep.AskingUndo>(model.step).answer)
            assertEquals(1, model.state.value.installed.size)
        }

    @Test
    fun goesBackOneStepAtATime() =
        test { model, patching ->
            openPreview(model)
            patching.choosePlace(inArchive = true)
            assertIs<PatchingStep.ChoosingPlace>(model.step)
            model.back()
            assertIs<PatchingStep.Previewing>(model.step)
            model.back()
            assertNull(model.state.value.patching)
        }

    @Test
    fun saysWhenCleaningUpFailed() =
        test(before = { service.notRecovered = listOf("French") }) { model, _ ->
            assertTrue(problemMessages(model.state.value).single().contains("French"))
        }

    @Test
    fun writesSizes() {
        assertEquals(listOf("1 KB", "12 MB", "1.5 GB"), listOf(10L, 12_345_678L, 1_550_000_000L).map(::sizeText))
    }

    private val AppModel.step get() = state.value.patching?.step

    private fun game(model: AppModel) =
        model.state.value.library
            .first { it.title == "Beta" }

    private fun TestScope.openPreview(model: AppModel) {
        val patching = model.patching!!
        patching.chooseFile(game(model), patch("r10"))
        testScheduler.advanceUntilIdle()
        val listing = assertIs<PatchingStep.ChoosingFile>(model.step).listing!!
        patching.check(listing.entries.first())
        testScheduler.advanceUntilIdle()
        assertIs<PatchingStep.Previewing>(model.step)
    }

    private fun test(
        before: () -> Unit = {},
        test: suspend TestScope.(AppModel, PatchingModel) -> Unit,
    ) = runTest {
        before()
        val model = world.model(this)
        model.patching!!.start()
        model.scan()
        testScheduler.advanceUntilIdle()
        test(model, model.patching)
    }
}
