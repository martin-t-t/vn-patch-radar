package io.github.martintt.vnpatchradar.ui

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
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

@OptIn(ExperimentalCoroutinesApi::class)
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
    fun asksBeforeInstallingWhatMayBeMalware() =
        test { model, patching ->
            val dangerous = patch("r1", link = "https://github.com/me/patch", notes = "It has a virus.")
            val fromPage = patch("r2", notes = "It has a virus.")
            val withoutLink = fromPage.copy(links = emptyList())
            val starts =
                listOf<() -> Unit>(
                    { patching.get(game(model), dangerous) },
                    { patching.get(game(model), fromPage) },
                    { patching.get(game(model), withoutLink) },
                    { patching.chooseFile(game(model), dangerous) },
                )
            starts.forEach { start ->
                start()
                testScheduler.advanceUntilIdle()
                assertEquals(PatchingStep.Warning("It has a virus."), model.step)
                assertTrue(model.back())
                assertNull(model.state.value.patching)
                // It counts for one time only.
                patching.ignoreWarning()
                assertNull(model.state.value.patching)

                start()
                patching.ignoreWarning()
                testScheduler.advanceUntilIdle()
                assertTrue(model.step !is PatchingStep.Warning)
                assertTrue(model.back())
            }

            // A file that arrives after the page was opened from the list.
            patching.expectDownload(game(model), fromPage)
            testScheduler.runCurrent()
            service.downloads.tryEmit(FileEntry("french.zip", "/home/Downloads/french.zip", false, 1))
            testScheduler.runCurrent()
            patching.checkDownload()
            assertIs<PatchingStep.Warning>(model.step)
            patching.ignoreWarning()
            testScheduler.runCurrent()
            assertIs<PatchingStep.Previewing>(model.step)
        }

    @Test
    fun noticesThatThePatchIsThereAlready() =
        test { model, patching ->
            service.whileInstalling = { throw PatchingException(PatchingProblem.ALREADY_THERE) }
            openPreview(model)
            patching.install()
            testScheduler.advanceUntilIdle()

            assertEquals("Already installed", assertIs<PatchingStep.Finished>(model.step).title)
            assertEquals(1, world.saved?.installedElsewhere?.size)
            assertEquals(emptyList(), model.state.value.installed)
        }

    @Test
    fun installsAndUndoesInGameNative() =
        test { model, patching ->
            service.canPrepare = true
            val game = game(model).let { it.copy(game = it.game.copy(folder = null)) }
            val patch = patch("r1", link = "https://github.com/me/patch")
            patching.get(game, patch)
            testScheduler.advanceTimeBy(1_000)
            assertEquals(listOf("VN Patches", "1-Gamma"), assertIs<PatchingStep.InGameNative>(model.step).patch.place)

            // The user can try again after a mistake.
            service.status = PreparedStatus.NO_GAME
            testScheduler.advanceTimeBy(3_000)
            assertEquals(PreparedStatus.NO_GAME, assertIs<PatchingStep.InGameNative>(model.step).patch.status)
            service.status = PreparedStatus.INSTALLED
            service.installs += InstalledPatchInfo(-1, game.game.key, "r1", "French")
            testScheduler.advanceUntilIdle()
            assertIs<PatchingStep.Finished>(model.step)
            assertEquals(1, model.state.value.installed.size)

            service.undoAnswer = { UndoAnswer.InGameNative(PreparedPatch(1, listOf("VN Patches", "1-Gamma"))) }
            patching.askUndo(game, service.installs.single())
            patching.undo()
            // It is still installed until the other script ran.
            testScheduler.advanceTimeBy(5_000)
            assertTrue(assertIs<PatchingStep.InGameNative>(model.step).undo)
            service.status = PreparedStatus.UNDONE
            service.installs.clear()
            testScheduler.advanceUntilIdle()
            assertIs<PatchingStep.Finished>(model.step)
            assertEquals(emptyList(), model.state.value.installed)
        }

    @Test
    fun stopsWaitingForGameNativeWhenTheUserLeaves() =
        test { model, patching ->
            service.canPrepare = true
            val game = game(model).let { it.copy(game = it.game.copy(folder = null)) }
            patching.get(game, patch("r1", link = "https://github.com/me/patch"))
            testScheduler.advanceTimeBy(1_000)
            assertTrue(model.back())
            testScheduler.advanceUntilIdle()
            assertNull(model.state.value.patching)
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
    fun offersWhatWasDownloadedAfterThePageWasOpened() =
        test { model, patching ->
            fun download() = model.state.value.download
            val beta = game(model)
            patching.expectDownload(beta, patch("r10"))
            testScheduler.runCurrent()
            assertEquals(ExpectedDownload(beta, patch("r10")), download())
            // Opening the page again goes on waiting.
            patching.expectDownload(beta, patch("r10"))
            testScheduler.runCurrent()
            assertEquals(1, service.watches)

            service.downloads.emit(french.copy(name = "wrong.zip"))
            testScheduler.runCurrent()
            patching.dismissDownload()
            assertNull(download()?.file)
            service.downloads.emit(french)
            testScheduler.runCurrent()
            assertEquals(french, download()?.file)
            assertNull(model.state.value.patching)

            patching.checkDownload()
            testScheduler.runCurrent()
            assertIs<PatchingStep.Previewing>(model.step)
            assertEquals(emptyList(), service.installs)
            patching.install()
            testScheduler.runCurrent()
            assertEquals("r10", service.installs.single().patchId)
            assertNull(download())
            assertEquals(0, service.downloads.subscriptionCount.value)
        }

    @Test
    fun stopsWaitingForADownload() =
        test { model, patching ->
            patching.expectDownload(game(model), patch("r10"))
            testScheduler.advanceUntilIdle()
            assertNull(model.state.value.download)

            // What was found stays.
            patching.expectDownload(game(model), patch("r10"))
            testScheduler.runCurrent()
            service.downloads.emit(french)
            testScheduler.advanceUntilIdle()
            assertEquals(
                french,
                model.state.value.download
                    ?.file,
            )
            assertEquals(0, service.downloads.subscriptionCount.value)
            patching.dismissDownload()
            assertNull(model.state.value.download)
        }

    @Test
    fun anotherPageReplacesTheFirst() =
        test { model, patching ->
            patching.expectDownload(game(model), patch("r10"))
            testScheduler.runCurrent()
            service.downloads.emit(french)
            testScheduler.runCurrent()
            patching.expectDownload(game(model), patch("r11"))
            testScheduler.runCurrent()
            assertEquals(ExpectedDownload(game(model), patch("r11")), model.state.value.download)
            assertEquals(1, service.downloads.subscriptionCount.value)
        }

    @Test
    fun aDownloadThatDoesNotWorkLeadsToTheFiles() =
        test { model, patching ->
            patching.expectDownload(game(model), patch("r10"))
            testScheduler.runCurrent()
            service.downloads.emit(french.copy(path = "/home/Downloads/broken.rar"))
            testScheduler.runCurrent()
            patching.checkDownload()
            testScheduler.runCurrent()
            val step = assertIs<PatchingStep.ChoosingFile>(model.step)
            assertEquals(PatchingProblem.RAR, step.problem?.problem)
            assertEquals("Downloads", step.listing?.name)
        }

    @Test
    fun downloadsAndThenShowsThePreview() =
        test { model, patching ->
            val saved = CompletableDeferred<Unit>()
            service.whileDownloading = {
                it(500_000, 2_000_000)
                saved.await()
            }
            patching.expectDownload(game(model), online)
            testScheduler.runCurrent()
            patching.download(game(model), online)
            testScheduler.runCurrent()
            assertEquals(PatchingStep.Downloading("french.zip", 500_000, 2_000_000), model.step)
            // Otherwise its own file would be offered again.
            assertNull(model.state.value.download)
            // A slip on the controller does not lose the download.
            model.show(Section.SETTINGS)
            assertIs<PatchingStep.Downloading>(model.step)

            saved.complete(Unit)
            testScheduler.runCurrent()
            assertEquals("/home/Downloads/french.zip", assertIs<PatchingStep.Previewing>(model.step).file)
            patching.install()
            testScheduler.runCurrent()
            assertEquals("r10", service.installs.single().patchId)
        }

    @Test
    fun aDownloadCanBeCancelled() =
        test { model, patching ->
            var cleaned = false
            service.whileDownloading = {
                try {
                    awaitCancellation()
                } finally {
                    cleaned = true
                }
            }
            patching.download(game(model), online)
            testScheduler.runCurrent()
            model.back()
            testScheduler.runCurrent()
            assertTrue(cleaned)
            assertNull(model.state.value.patching)

            cleaned = false
            patching.download(game(model), online)
            testScheduler.runCurrent()
            patching.finish()
            assertTrue(cleaned)
        }

    @Test
    fun aFailedDownloadCanBeTriedAgain() =
        test { model, patching ->
            service.downloadProblem = PatchingProblem.NOT_CONNECTED
            patching.download(game(model), online)
            testScheduler.runCurrent()
            assertEquals(
                PatchingProblem.NOT_CONNECTED,
                assertIs<PatchingStep.ChoosingDownload>(model.step).problem?.problem,
            )
            service.downloadProblem = null
            service.onlineFiles = emptyList()
            patching.findFiles()
            testScheduler.runCurrent()
            assertEquals(
                PatchingProblem.NOTHING_TO_DOWNLOAD,
                assertIs<PatchingStep.ChoosingDownload>(model.step).problem?.problem,
            )
        }

    @Test
    fun writesSizes() {
        assertEquals(listOf("1 KB", "12 MB", "1.5 GB"), listOf(10L, 12_345_678L, 1_550_000_000L).map(::sizeText))
    }

    private val online = patch("r10", link = "https://github.com/me/patch")
    private val french = FileEntry("french.zip", "/home/Downloads/french.zip", false, 12_345_678)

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
