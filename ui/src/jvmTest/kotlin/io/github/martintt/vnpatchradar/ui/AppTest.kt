package io.github.martintt.vnpatchradar.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runSkikoComposeUiTest
import androidx.compose.ui.unit.dp
import io.github.martintt.vnpatchradar.core.DetectionProblem
import io.github.martintt.vnpatchradar.core.DetectionResult
import io.github.martintt.vnpatchradar.core.InstalledGame
import io.github.martintt.vnpatchradar.core.Store
import io.github.martintt.vnpatchradar.core.download.DownloadableFile
import io.github.martintt.vnpatchradar.core.settings.Settings
import io.github.martintt.vnpatchradar.core.vndb.VndbException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class AppTest {
    private val world = FakeWorld()

    @Test
    fun clickingShowsAGameLargeAndThenItsPatches() =
        listOf(WIDE, SMALL).forEach { size ->
            app(size) {
                onNodeWithText("A patch in French for your version.").assertIsDisplayed()
                tile("Alpha").performClick()
                onNodeWithText("Not available in French yet.").assertIsDisplayed()
                tile("Alpha").performClick()
                onNodeWithText("Show 1 patch in other languages").assertIsDisplayed()
                tile("Beta").assertDoesNotExist()

                onNodeWithText("Back to library").performClick()
                tile("Beta").performClick()
                // The one for adults is hidden.
                onNodeWithText("All 3 patches").performClick()
                onNodeWithText("French translation").assertIsDisplayed()
            }
        }

    @Test
    fun saysWhatIsKnownBelowTheCovers() =
        app(WIDE) {
            tile("Beta").assert(hasText("French"))
            tile("Alpha").assert(hasText("Other patches"))
            tile("Gamma").assert(hasText("No patch"))
        }

    @Test
    fun installsFromTheLibraryWithKeysOnly() =
        listOf(WIDE, SMALL).forEach { size ->
            world.patches = mapOf("Beta" to listOf(patch("r10", link = "https://github.com/me/patch")))
            patchingApp(size) { patching ->
                press(Key.DirectionDown)
                tile("Beta").assertIsFocused()
                pressUntilFocused(Key.DirectionUp, "Install in French", "Details")
                pressUntilFocused(Key.DirectionLeft, "Install in French")
                press(Key.Enter)
                onNodeWithText("Ready to install").assertIsDisplayed()
                onNodeWithText("Install").assertIsFocused()
                press(Key.Enter)
                assertEquals(1, patching.installs.size)
                press(Key.Escape)

                tile("Beta").assertIsFocused()
                tile("Beta").assert(hasText("Installed"))
                onNodeWithText("The patch in French is installed.").assertIsDisplayed()
                onNodeWithText("Install in French").assertDoesNotExist()
            }
        }

    @Test
    fun goesBackDownToTheSelectedGame() =
        app(WIDE) {
            press(Key.DirectionDown)
            press(Key.DirectionRight)
            press(Key.DirectionRight)
            tile("Gamma").assertIsFocused()
            pressUntilFocused(Key.DirectionUp, "Details")
            press(Key.DirectionDown)
            tile("Gamma").assertIsFocused()
        }

    @Test
    fun arrowsForTheMouseGoFromGameToGame() =
        listOf(WIDE, SMALL).forEach { size ->
            app(size) {
                onNodeWithContentDescription("Previous game").assertDoesNotExist()
                onNodeWithContentDescription("Next game").performClick()
                onNodeWithText("Not available in French yet.").assertIsDisplayed()
                onNodeWithContentDescription("Next game").performClick()
                onNodeWithText("No patch is known.").assertIsDisplayed()
                onNodeWithContentDescription("Next game").assertDoesNotExist()
                onNodeWithContentDescription("Previous game").performClick()
                onNodeWithText("Not available in French yet.").assertIsDisplayed()

                press(Key.DirectionDown)
                onNodeWithContentDescription("Previous game").assertDoesNotExist()
            }
        }

    @Test
    fun arrowsAndWheelReachGamesOutOfSight() {
        manyGames()
        app(SMALL) {
            tile("Game 49").assertDoesNotExist()
            repeat(39) { onNodeWithContentDescription("Next game").performClick() }
            tile("Game 49").assertIsDisplayed()
        }
        app(SMALL) {
            tile("Game 10").performMouseInput {
                moveTo(center)
                scroll(100f)
            }
            waitForIdle()
            tile("Game 49").assertIsDisplayed()
        }
    }

    @Test
    fun showsAllGamesAtOnce() =
        listOf(WIDE, SMALL).forEach { size ->
            world.saved = null
            app(size) {
                onNodeWithContentDescription("Show all games").performClick()
                assertEquals(true, world.saved?.libraryGrid)
                onNodeWithText("3 visual novels").assertIsDisplayed()
                tile("Alpha").performClick()
                onNodeWithText("Show 1 patch in other languages").assertIsDisplayed()
                onNodeWithText("Back to library").performClick()
                onNodeWithText("3 visual novels").assertIsDisplayed()
                onNodeWithContentDescription("Show one row").performClick()
                onNodeWithText("Not available in French yet.").assertIsDisplayed()
            }
        }

    @Test
    fun keysReachEveryGameWhenAllAreShown() {
        manyGames()
        world.saved = Settings(setOf("fr"), libraryGrid = true)
        listOf(WIDE, SMALL).forEach { size ->
            app(size) {
                press(Key.DirectionDown)
                tile("Game 10").assertIsFocused()
                press(Key.DirectionRight)
                tile("Game 11").assertIsFocused()
                pressUntilFocused(Key.DirectionDown, "Game 49", "Game 48", "Game 47", "Game 46", "Game 45", "Game 44")
                press(Key.Enter)
                onNodeWithText("Back to library").assertIsFocused()
                press(Key.Escape)
                onNode(isFocused()).assert(hasTestTag(GAME_TAG))
            }
        }
    }

    @Test
    fun coversTheAppUntilItIsDrawn() =
        runSkikoComposeUiTest(WIDE) {
            mainClock.autoAdvance = false
            val model = world.model(CoroutineScope(Dispatchers.Unconfined))
            model.scan()
            setContent { Opening(model) { Box(Modifier) } }
            onNodeWithText(APP_NAME).assertIsDisplayed()
            mainClock.advanceTimeBy(500)
            onNodeWithText(APP_NAME).assertDoesNotExist()
        }

    @Test
    fun aLongScanDoesNotKeepTheAppCovered() =
        runSkikoComposeUiTest(WIDE) {
            mainClock.autoAdvance = false
            world.identify = { awaitCancellation() }
            val model = world.model(CoroutineScope(Dispatchers.Unconfined))
            model.scan()
            setContent { Opening(model) { Box(Modifier) } }
            mainClock.advanceTimeBy(1000)
            onNodeWithText(APP_NAME).assertIsDisplayed()
            mainClock.advanceTimeBy(1000)
            onNodeWithText(APP_NAME).assertDoesNotExist()
        }

    @Test
    fun remembersPatchesThatWereInstalledByHand() =
        app(WIDE) {
            open("Beta")
            onAllNodesWithText("More")[0].performClick()
            onNodeWithText("I already have it").performScrollTo().performClick()
            onNodeWithText("Installed · Fan-made", substring = true).assertExists()
            assertEquals(1, world.saved?.installedElsewhere?.size)
            onNodeWithText("I do not have it").performScrollTo().performClick()
            onNodeWithText("Installed · Fan-made", substring = true).assertDoesNotExist()
            assertEquals(emptySet(), world.saved?.installedElsewhere)
        }

    @Test
    fun adultPatchesAreHiddenAndCountedUntilTurnedOn() =
        app(WIDE) {
            open("Beta")
            details().performScrollToNode(hasText("Hidden: 1 patch with adult content", substring = true))
            onNodeWithText("Restoration patch").assertDoesNotExist()

            onNodeWithText("Back to library").performClick()
            onNodeWithText("Settings").performClick()
            onNodeWithText("Restoration / 18+ patches").performClick()
            assertEquals(true, world.saved?.showAdult)
            onNodeWithText("Library").performClick()
            open("Beta")

            details().performScrollToNode(hasText("Restoration patch"))
            onNodeWithText("Hidden", substring = true).assertDoesNotExist()
        }

    @Test
    fun otherLanguagesAreShownOnRequest() =
        app(WIDE) {
            open("Alpha")
            onNodeWithText("No patch in French.").assertIsDisplayed()
            onNodeWithText("Show 1 patch in other languages").performClick()
            onNodeWithText("German translation").assertIsDisplayed()
        }

    @Test
    fun searchesByTitle() =
        app(WIDE) {
            onNodeWithContentDescription("Search and sort").performClick()
            onNodeWithText("Search your games").performTextInput("gam")
            tile("Gamma").assertIsDisplayed()
            tile("Beta").assertDoesNotExist()
        }

    @Test
    fun filtersOnYourLanguages() =
        app(WIDE) {
            onNodeWithContentDescription("Search and sort").performClick()
            onNodeWithText("Show: all games").performClick()
            tile("Beta").assertIsDisplayed()
            tile("Alpha").assertDoesNotExist()
        }

    @Test
    fun linksOpenInTheBrowserOrAsQrCode() =
        app(WIDE) {
            open("Beta")
            onAllNodesWithText("Open patch page")[0].performClick()
            assertEquals(listOf("https://example.org/r10"), world.opened)

            onAllNodesWithText("More")[0].performClick()
            onNodeWithText("QR code").performScrollTo().performClick()
            onNode(hasContentDescription("QR code for https://example.org/r10")).assertIsDisplayed()
            onNodeWithText("Close").performClick()
            onNodeWithText("Close").assertDoesNotExist()
        }

    @Test
    fun showsTheQrCodeWhenNoBrowserOpens() =
        app(WIDE, openUri = { error("no browser") }) {
            open("Beta")
            onAllNodesWithText("Open patch page")[0].performClick()
            onNodeWithText("No browser could be opened on this device.").assertIsDisplayed()
        }

    @Test
    fun keyboardAloneReachesPatchesAndComesBack() =
        listOf(WIDE, SMALL).forEach { size ->
            world.opened.clear()
            app(size) {
                focusTile("Beta")
                press(Key.Enter)
                onNodeWithText("Back to library").assertIsFocused()

                pressUntilFocused(Key.DirectionDown, "Open patch page")
                press(Key.Enter)
                assertEquals(listOf("https://example.org/r10"), world.opened)

                press(Key.Escape)
                tile("Beta").assertIsFocused()
            }
        }

    @Test
    fun arrowsWorkFromTheStart() =
        listOf(WIDE, SMALL).forEach { size ->
            app(size) {
                press(Key.DirectionDown)
                tile("Beta").assertIsFocused()
                press(Key.DirectionRight)
                tile("Alpha").assertIsFocused()
            }
        }

    @Test
    fun arrowsWorkInEverySection() =
        app(SMALL) {
            press(Key.ButtonR1)
            press(Key.ButtonR1)
            pressUntilFocused(Key.DirectionDown, "Machine translations")
            pressUntilFocused(Key.DirectionDown, "VNDB data licence", "VNDB")
        }

    @Test
    fun arrowsLeaveTheSearchField() =
        app(WIDE) {
            onNodeWithContentDescription("Search and sort").performClick()
            onNodeWithText("Search your games").performClick()
            pressUntilFocused(Key.DirectionDown, "Beta")
            tile("Beta").assertIsFocused()
        }

    @Test
    fun keyboardAloneChangesSettings() =
        app(SMALL) {
            pressUntilFocused(Key.Tab, "Settings")
            press(Key.Enter)
            pressUntilFocused(Key.DirectionDown, "Restoration / 18+ patches")
            press(Key.Spacebar)
            assertEquals(true, world.saved?.showAdult)

            press(Key.Escape)
            tile("Beta").assertIsDisplayed()
        }

    @Test
    fun hintsAppearOnlyWhileAControllerIsUsed() =
        app(WIDE) {
            onNodeWithText("Switch section").assertDoesNotExist()
            press(Key.DirectionDown)
            onNodeWithText("Switch section").assertDoesNotExist()

            press(Key.ButtonR1)
            onNodeWithText("Switch section").assertIsDisplayed()
            onNodeWithText("Not known to VNDB (1)").assertIsDisplayed()
            press(Key.DirectionDown)
            onNodeWithText("Switch section").assertIsDisplayed()

            press(Key.ButtonB)
            tile("Beta").assertIsDisplayed()
            tile("Beta").performClick()
            onNodeWithText("Switch section").assertDoesNotExist()
        }

    @Test
    fun hintsAreShownFromTheStartOnTheDeck() =
        app(WIDE, keysAreController = true) {
            onNodeWithText("View patches").assertIsDisplayed()
            onNodeWithText("Switch section").assertDoesNotExist()
        }

    @Test
    fun explainsMissingSteam() {
        world.detected = DetectionResult(emptyList(), listOf(DetectionProblem.LauncherNotFound))
        app(SMALL) {
            onNodeWithText("Steam was not found", substring = true).assertIsDisplayed()
            onNodeWithText("No games found").assertIsDisplayed()
        }
    }

    @Test
    fun explainsBeingOffline() {
        world.patchProblem = VndbException.Unreachable(Exception())
        app(SMALL) {
            onNodeWithText("last known patches", substring = true).assertIsDisplayed()
            tile("Beta").assertIsDisplayed()
        }
    }

    @Test
    fun explainsThatNothingIsAVisualNovel() {
        world.detected = DetectionResult(world.games.takeLast(1))
        app(SMALL) { onNodeWithText("No visual novels found").assertIsDisplayed() }
    }

    @Test
    fun creditsVndb() =
        app(SMALL) {
            onNodeWithText("Settings").performClick()
            onNodeWithText("VNDB data licence").performScrollTo().performClick()
            assertEquals(listOf("https://vndb.org/d17#4"), world.opened)
        }

    @Test
    fun setupLeadsToTheFolderPicker() {
        world.detected = DetectionResult(emptyList(), listOf(DetectionProblem.FolderNotChosen))
        app(SMALL, gameNative = setup) {
            onNodeWithText("Connect GameNative").assertIsDisplayed()
            pressUntilFocused(Key.DirectionDown, "Open GameNative")
            press(Key.DirectionRight)
            press(Key.Enter)
            press(Key.DirectionLeft)
            press(Key.Enter)
            assertEquals(listOf("picker", "GameNative"), world.opened)
        }
    }

    @Test
    fun setupExplainsLostAccessAndEmptyFolder() =
        mapOf(
            DetectionProblem.FolderAccessLost to "can no longer read",
            DetectionProblem.FolderEmpty to "no list from GameNative yet",
        ).forEach { (problem, text) ->
            world.detected = DetectionResult(emptyList(), listOf(problem))
            app(SMALL, gameNative = setup) {
                onNodeWithText(text, substring = true).assertIsDisplayed()
                onNodeWithText("Choose the folder").performScrollTo().assertIsDisplayed()
            }
        }

    @Test
    fun folderCanBeChangedLater() =
        app(SMALL, gameNative = setup) {
            onNodeWithText("Connect GameNative").assertDoesNotExist()
            onNodeWithText("Settings").performClick()
            onNodeWithText("Choose another folder").performScrollTo().performClick()
            assertEquals(listOf("picker"), world.opened)
        }

    @Test
    fun matchesChangesAndRemovesAGame() =
        listOf(WIDE, SMALL).forEach { size ->
            world.matches.clear()
            app(size) {
                onNodeWithText("Unidentified").performClick()
                onNodeWithText("Racing").performClick()
                onNodeWithText("2011").assertIsDisplayed()
                onNodeWithText("No release date").assertIsDisplayed()
                onNode(hasClickAction() and hasText("Racing Hearts")).performClick()

                onNodeWithText("Matched by you to Racing Hearts").assertIsDisplayed()
                onNodeWithText("which edition you have", substring = true).assertIsDisplayed()
                onNodeWithText("French translation").performScrollTo().assertIsDisplayed()

                onNodeWithText("Options").performScrollTo().performClick()
                onNodeWithText("Change match").performClick()
                onNodeWithText("Your match").assertIsDisplayed()
                onNodeWithText("Not a visual novel").assertDoesNotExist()
                onNodeWithText("Racing Hearts 2").performClick()
                onNodeWithText("Matched by you to Racing Hearts 2").assertIsDisplayed()

                if (onAllNodesWithText("Remove match").fetchSemanticsNodes().isEmpty()) {
                    onNodeWithText("Options").performClick()
                }
                onNodeWithText("Remove match").performClick()
                onNodeWithText("Unidentified").performClick()
                onNodeWithText("Racing").assertIsDisplayed()
                assertEquals(emptyMap(), world.matches)
            }
        }

    @Test
    fun hidesAGameAndBringsItBack() =
        app(SMALL) {
            onNodeWithText("Unidentified").performClick()
            onNodeWithText("Racing").performClick()
            onNodeWithText("Not a visual novel").performClick()
            onNodeWithText("Racing").assertDoesNotExist()

            onNodeWithText("Show hidden games (1)").performClick()
            onNodeWithText("Racing").performClick()
            onNodeWithText("Stop hiding this game").performClick()
            onNodeWithText("Not known to VNDB (1)").assertIsDisplayed()
            onNodeWithText("Racing").assertIsDisplayed()
        }

    @Test
    fun searchesAgainAndExplainsProblems() =
        app(SMALL) {
            onNodeWithText("Unidentified").performClick()
            onNodeWithText("Racing").performClick()
            world.search = { emptyList() }
            onNode(hasSetTextAction()).performTextReplacement("Something else")
            press(Key.Enter)
            assertEquals(listOf("Racing", "Something else"), world.searches)
            onNodeWithText("Nothing found", substring = true).assertIsDisplayed()

            world.search = { throw VndbException.Unreachable(Exception()) }
            onNodeWithText("Search VNDB").performClick()
            onNodeWithText("could not be reached", substring = true).assertIsDisplayed()
        }

    @Test
    fun controllerAloneMatchesAndHidesGames() {
        val others = (1..30).map { InstalledGame(Store.GOG, null, "Other ${it + 10}") }
        world.detected = DetectionResult(world.games + others)
        listOf(WIDE, SMALL).forEach { size ->
            world.matches.clear()
            app(size) {
                press(Key.ButtonR1)
                onNodeWithText("Find on VNDB").assertIsDisplayed()
                pressUntilFocused(Key.DirectionDown, "Other 30")
                press(Key.Enter)
                onNodeWithText("Back").assertIsFocused()

                // Going back leaves the list where it was.
                press(Key.ButtonB)
                onNode(isFocused() and hasText("Other 30")).assertIsDisplayed()
                press(Key.Enter)
                press(Key.DirectionRight)
                press(Key.Enter)
                onNodeWithText("Other 30").assertDoesNotExist()
                onNode(isFocused() and hasText("Other 31")).assertIsDisplayed()

                press(Key.Enter)
                pressUntilFocused(Key.DirectionDown, "Racing Hearts")
                press(Key.Enter)
                onNodeWithText("Matched by you to Racing Hearts").assertIsDisplayed()
                onNodeWithText("Back to library").assertIsFocused()

                pressUntilFocused(Key.Tab, "Options")
                press(Key.Enter)
                pressUntilFocused(Key.Tab, "Change match")
                press(Key.Enter)
                onNodeWithText("Back").assertIsFocused()
                press(Key.ButtonB)
                onNodeWithText("Back to library").assertIsFocused()
                press(Key.ButtonB)
                tile("Other 31").assertIsFocused()
            }
        }
    }

    @Test
    fun touchShowsPatchesOnTheSecondScreenOnly() =
        listOf(WIDE, SMALL).forEach { size ->
            world.matches.clear()
            app(size, secondScreen = SecondScreenState.SHOWN) {
                // Without a choice, both screens show the same game.
                onNodeWithText("French translation").assertIsDisplayed()
                tile("Alpha").performClick()
                onNodeWithText("French translation").assertDoesNotExist()
                onNodeWithText("No patch in French.").assertIsDisplayed()
                tile("Alpha").performClick()
                onNodeWithText("Back to library").assertDoesNotExist()

                onNodeWithText("Unidentified").performClick()
                onNodeWithText("Racing").performClick()
                onNode(hasClickAction() and hasText("Racing Hearts")).performClick()
                onNodeWithText("Matched by you to Racing Hearts").assertIsDisplayed()
                tile("Alpha").assertIsDisplayed()

                onNodeWithText("Options").performClick()
                onNodeWithText("Change match").performClick()
                onNodeWithText("Your match").assertIsDisplayed()
                onNodeWithText("Back").performClick()
                if (onAllNodesWithText("Remove match").fetchSemanticsNodes().isEmpty()) {
                    onNodeWithText("Options").performClick()
                }
                onNodeWithText("Remove match").performClick()
                onNodeWithText("Matched by you", substring = true).assertDoesNotExist()
            }
        }

    @Test
    fun secondScreenInstallsAndUndoesPatches() =
        patchingApp(SMALL, secondScreen = SecondScreenState.SHOWN) { patching ->
            // Both screens show the steps, and the second one comes last.
            fun tapLast(text: String) = onAllNodesWithText(text).onLast().performClick()

            world.opened.clear()
            onAllNodesWithText("Install")[0].performClick()
            onAllNodesWithText("Get the file").assertCountEquals(2)
            tapLast("Open the site")
            assertEquals(listOf("https://example.org/r10"), world.opened)
            assertEquals(1, patching.watches)
            patching.downloads.tryEmit(FileEntry("french.zip", "/home/Downloads/french.zip", false, 12_345_678))
            waitForIdle()
            onAllNodesWithText("Ready to install").assertCountEquals(2)
            tapLast("Install")
            assertEquals(1, patching.installs.size)
            tapLast("Back to patches")

            onNodeWithText("Installed (1)").assertIsDisplayed()
            tile("Beta").assert(hasText("Installed"))
            tapLast("Undo patch")
            tapLast("Undo patch")
            assertEquals(emptyList(), patching.installs)
        }

    @Test
    fun secondScreenAsksForFileAccess() =
        patchingApp(SMALL, setupWith(FileAccess.MISSING), SecondScreenState.SHOWN) {
            tile("Gamma").performClick()
            onNodeWithText("Allow access").performClick()
            assertEquals(listOf("access"), world.opened)
        }

    @Test
    fun controllerShowsPatchesOnTheSecondScreenWhileMoving() =
        app(SMALL, secondScreen = SecondScreenState.SHOWN) {
            press(Key.DirectionDown)
            onNodeWithText("French translation").assertIsDisplayed()
            press(Key.DirectionRight)
            onNodeWithText("French translation").assertDoesNotExist()
            onNodeWithText("No patch in French.").assertIsDisplayed()

            press(Key.Enter)
            onNodeWithText("Back to library").assertIsFocused()
            press(Key.Escape)
            tile("Alpha").assertIsFocused()
        }

    @Test
    fun secondScreenOpensLinksOrShowsTheQrCode() {
        var browser = true
        app(
            SMALL,
            secondScreen = SecondScreenState.SHOWN,
            openUri = { if (browser) world.opened += it else error("") },
        ) {
            tile("Beta").performClick()
            onAllNodesWithText("Open patch page")[0].performClick()
            assertEquals(listOf("https://example.org/r10"), world.opened)

            browser = false
            onAllNodesWithText("Open patch page")[0].performClick()
            onNodeWithText("No browser could be opened on this device.").assertIsDisplayed()
            onNodeWithText("Close").performClick()
            onNodeWithText("French translation").assertIsDisplayed()
        }
    }

    @Test
    fun secondScreenCanBeTurnedOffWhereThereIsOne() {
        app(SMALL) {
            onNodeWithText("Settings").performClick()
            onNodeWithText("Use both screens").assertDoesNotExist()
        }
        app(SMALL, secondScreen = SecondScreenState.UNUSED) {
            onNodeWithText("Settings").performClick()
            onNodeWithText("Use both screens").performScrollTo().performClick()
            assertEquals(false, world.saved?.useSecondScreen)
        }
    }

    @Test
    fun installsAPatchAndUndoesIt() =
        patchingApp(WIDE) { patching ->
            open("Beta")
            fromAFile()
            onNodeWithText("french.zip").performClick()
            onNodeWithText("Ready to install").assertIsDisplayed()
            onNodeWithText("Patch r10, for Beta").assertIsDisplayed()
            onNodeWithText("Take: patch").assertDoesNotExist()
            onNodeWithText("Details").performClick()
            onNodeWithText("Take: patch").assertIsDisplayed()
            onNodeWithText("Put in: the main folder of the game").assertIsDisplayed()
            onNodeWithText("Replaced, with a backup (1)").assertIsDisplayed()
            onNodeWithText("fr/font.ttf").assertIsDisplayed()
            onNodeWithText("Install").performClick()
            assertEquals(listOf(InstalledPatchInfo(1, "${world.games[1].key}", "r10", "Patch r10")), patching.installs)

            onNodeWithText("Back to patches").performClick()
            onNodeWithText("Installed (1)").assertIsDisplayed()
            onNodeWithText("Installed · Fan-made", substring = true).assertExists()
            open("Alpha")
            onNodeWithText("Installed (1)").assertDoesNotExist()

            open("Beta")
            onNodeWithText("Undo patch").performClick()
            onNodeWithText("Undo this patch?").assertIsDisplayed()
            onNodeWithText("Undo patch").performClick()
            assertEquals(emptyList(), patching.installs)
            onNodeWithText("Back to patches").performClick()
            onNodeWithText("Installed (1)").assertDoesNotExist()
        }

    @Test
    fun asksWhereThePatchBelongs() =
        patchingApp(SMALL) { patching ->
            patching.isCertain = false
            open("Beta")
            onNodeWithText("Options").performClick()
            onNodeWithText("Install another patch").performClick()
            onNodeWithText("french.zip").performClick()
            onNodeWithText("Is this the right place?").assertIsDisplayed()
            onNodeWithText("Yes, install here").assertIsDisplayed()

            onNodeWithText("Put in: the main folder of the game").performClick()
            onNodeWithText("Data").performClick()
            onNodeWithText("Take: patch").performClick()
            onNodeWithText("Everything in the archive").performClick()
            assertEquals(PatchPlace("", "Data"), patching.places.last())
            onNodeWithText("Install").performClick()
            assertEquals("french.zip", patching.installs.single().title)
        }

    @Test
    fun controllerAloneInstallsAPatch() =
        listOf(WIDE, SMALL).forEach { size ->
            patchingApp(size) { patching ->
                focusTile("Beta")
                press(Key.Enter)
                pressUntilFocused(Key.DirectionDown, "Install", "More")
                if (onAllNodes(
                        isFocused() and hasText("Install"),
                    ).fetchSemanticsNodes().isNotEmpty()
                ) {
                    press(Key.DirectionRight)
                }
                press(Key.Enter)
                onNodeWithText("Install from a file").assertIsFocused()
                press(Key.Enter)
                onNodeWithText("Back").assertIsFocused()
                pressUntilFocused(Key.DirectionDown, "french.zip")
                press(Key.Enter)
                onNodeWithText("Install").assertIsFocused()
                pressUntilFocused(Key.DirectionRight, "Details")
                press(Key.Enter)
                pressUntilFocused(Key.DirectionDown, "fr/font.ttf")
                pressUntilFocused(Key.DirectionUp, "Install", "Back", "Hide details")
                pressUntilFocused(Key.DirectionLeft, "Install")
                press(Key.Enter)
                assertEquals(1, patching.installs.size)
                onNodeWithText("Back to patches").assertIsFocused()
                press(Key.Escape)
                onNodeWithText("Installed (1)").assertExists()
                onNodeWithText("Back to library").assertIsFocused()
                patching.installs.clear()
            }
        }

    @Test
    fun warnsAboutMalwareBeforeInstalling() =
        listOf(WIDE, SMALL).forEach { size ->
            world.patches = mapOf("Beta" to listOf(patch("r10", notes = "Reported to contain a virus.")))
            patchingApp(size) {
                focusTile("Beta")
                press(Key.Enter)
                onNodeWithText("Warning on VNDB: “Reported to contain a virus.”").assertExists()
                pressUntilFocused(Key.DirectionDown, "Install")
                press(Key.Enter)
                onNodeWithText("This patch may be dangerous").assertIsDisplayed()
                onNodeWithText("Back").assertIsFocused()
                press(Key.DirectionLeft)
                press(Key.Enter)
                onNodeWithText("Get the file").assertIsDisplayed()
            }
        }

    @Test
    fun goesOnWhenTheDownloadArrives() =
        listOf(WIDE, SMALL).forEach { size ->
            world.opened.clear()
            patchingApp(size) { patching ->
                focusTile("Beta")
                press(Key.Enter)
                pressUntilFocused(Key.DirectionDown, "Install")
                press(Key.Enter)
                onNodeWithText("Get the file").assertIsDisplayed()
                onNodeWithText("Open the site").assertIsFocused()
                // Nothing is expected before the user went there.
                assertEquals(0, patching.watches)
                press(Key.Enter)
                assertEquals(listOf("https://example.org/r10"), world.opened)
                onNodeWithText("Waiting for your download.", substring = true).assertIsDisplayed()

                patching.downloads.tryEmit(FileEntry("french.zip", "/home/Downloads/french.zip", false, 12_345_678))
                waitForIdle()
                onNodeWithText("Ready to install").assertIsDisplayed()
                onNodeWithText("french.zip").assertIsDisplayed()
                assertEquals(0, patching.installs.size)
                press(Key.Enter)
                assertEquals(1, patching.installs.size)
            }
        }

    @Test
    fun aDownloadIsOfferedAfterLeaving() =
        listOf(WIDE, SMALL).forEach { size ->
            patchingApp(size) { patching ->
                focusTile("Beta")
                press(Key.Enter)
                pressUntilFocused(Key.DirectionDown, "Install")
                press(Key.Enter)
                press(Key.Enter)
                press(Key.Escape)
                onNodeWithText("Waiting for your download.").assertExists()

                patching.downloads.tryEmit(FileEntry("french.zip", "/home/Downloads/french.zip", false, 12_345_678))
                waitForIdle()
                onNodeWithText("french.zip, 12 MB").assertIsDisplayed()
                onNodeWithText("Yes").assertIsFocused()
                press(Key.DirectionRight)
                press(Key.Enter)
                onNodeWithText("New download").assertDoesNotExist()
                onNodeWithText("Back to library").assertIsFocused()

                patching.downloads.tryEmit(FileEntry("french.zip", "/home/Downloads/french.zip", false, 12_345_678))
                waitForIdle()
                press(Key.Enter)
                onNodeWithText("Ready to install").assertIsDisplayed()
                assertEquals(0, patching.installs.size)
            }
        }

    @Test
    fun startsTheGameAfterwards() {
        world.patching = FakePatching()
        app(WIDE, canPlay = true) {
            open("Beta")
            fromAFile()
            onNodeWithText("french.zip").performClick()
            onNodeWithText("Install").performClick()
            onNodeWithText("Play").performClick()
            assertEquals(listOf("steam://rungameid/${world.games[1].storeId}"), world.opened)
        }
        world.patching = null
    }

    @Test
    fun downloadsAndInstallsWithKeysOnly() =
        listOf(WIDE, SMALL).forEach { size ->
            world.opened.clear()
            world.patches = mapOf("Beta" to listOf(patch("r10", link = "https://github.com/me/patch"), patch("r11")))
            patchingApp(size) { patching ->
                patching.onlineFiles =
                    listOf("a.zip", "b.zip").map { DownloadableFile(it, "https://example.org/$it", 5) }
                focusTile("Beta")
                press(Key.Enter)
                pressUntilFocused(Key.DirectionDown, "Install")
                press(Key.Enter)
                onNodeWithText("Which file do you want?").assertIsDisplayed()
                pressUntilFocused(Key.DirectionDown, "b.zip")
                press(Key.Enter)
                onNodeWithText("Ready to install").assertIsDisplayed()
                assertEquals(0, patching.installs.size)
                press(Key.Escape)

                patching.downloadProblem = PatchingProblem.SITE_REFUSED
                pressUntilFocused(Key.DirectionDown, "Install")
                press(Key.Enter)
                onNodeWithText("The site did not give the file.", substring = true).assertIsDisplayed()
                pressUntilFocused(Key.DirectionRight, "Open patch page")
                press(Key.Enter)
                assertEquals(listOf("https://github.com/me/patch"), world.opened)
                onNodeWithText("Waiting for your download.", substring = true).assertIsDisplayed()
            }
        }

    @Test
    fun problemsAreExplained() =
        patchingApp(WIDE) { patching ->
            open("Beta")
            fromAFile()
            onNodeWithText("broken.rar").performClick()
            onNodeWithText("RAR files do not work yet.", substring = true).assertIsDisplayed()

            patching.previewProblem = PatchingProblem.CONFLICT
            onNodeWithText("french.zip").performClick()
            onNodeWithText("Choose another folder.", substring = true).assertIsDisplayed()
            onNodeWithText("Install").assertDoesNotExist()
            patching.previewProblem = null
            onNodeWithText("Put in: the main folder of the game").performClick()
            onNodeWithText("Save").performClick()
            onNodeWithText("Install").assertIsDisplayed()
        }

    @Test
    fun controllerAloneRunsAnInstaller() =
        patchingApp(SMALL) { patching ->
            val running = CompletableDeferred<Unit>()
            patching.whileRunning = { running.await() }
            focusTile("Beta")
            press(Key.Enter)
            pressUntilFocused(Key.DirectionDown, "Install", "More")
            if (onAllNodes(
                    isFocused() and hasText("Install"),
                ).fetchSemanticsNodes().isNotEmpty()
            ) {
                press(Key.DirectionRight)
            }
            press(Key.Enter)
            onNodeWithText("Install from a file").assertIsFocused()
            press(Key.Enter)
            pressUntilFocused(Key.DirectionDown, "Setup.exe")
            press(Key.Enter)
            onNodeWithText("Ready to install").assertIsDisplayed()
            onNodeWithText("its own program: Setup.exe.", substring = true).assertIsDisplayed()
            onNodeWithText("1.5 GB", substring = true).assertIsDisplayed()
            // One press too many does not start it.
            onNodeWithText("Back").assertIsFocused()
            pressUntilFocused(Key.DirectionLeft, "Back up and start")
            press(Key.Enter)

            onNodeWithText("Follow the window of the patch").assertIsDisplayed()
            onNodeWithText("Z:\\games\\Beta").assertIsDisplayed()
            // Leaving would lose track of it.
            press(Key.Escape)
            onNodeWithText("Follow the window of the patch").assertIsDisplayed()
            running.complete(Unit)
            waitForIdle()
            onNodeWithText("Is it finished?").assertIsDisplayed()
            pressUntilFocused(Key.Tab, "Yes")
            press(Key.Enter)
            onNodeWithText("The patch is installed.", substring = true).assertIsDisplayed()
            pressUntilFocused(Key.Tab, "Back to patches")
            press(Key.Enter)
            onNodeWithText("Undo patch").assertExists()
        }

    @Test
    fun offersTheProgramInAnArchive() =
        patchingApp(WIDE) { patching ->
            patching.programInArchive = "Patcher.exe"
            open("Beta")
            fromAFile()
            onNodeWithText("french.zip").performClick()
            onNodeWithText("its own program: Patcher.exe.", substring = true).assertIsDisplayed()
            onNodeWithText("Back up and start").assertIsDisplayed()
        }

    @Test
    fun saysWhenAPatchReplacedNothing() =
        patchingApp(WIDE) { patching ->
            patching.files = emptyList<String>() to listOf("patch.bin")
            open("Beta")
            fromAFile()
            onNodeWithText("french.zip").performClick()
            onNodeWithText("Install").performClick()
            onNodeWithText("it only added files", substring = true).assertIsDisplayed()
        }

    @Test
    fun explainsWhyAnInstallerCannotRun() =
        patchingApp(WIDE) { patching ->
            patching.programProblem = PatchingProblem.NO_PROTON
            open("Beta")
            fromAFile()
            onNodeWithText("Setup.exe").performClick()
            onNodeWithText("Start the game once in Steam", substring = true).assertIsDisplayed()

            patching.programProblem = null
            patching.programResult = null
            // Its end is not noticed.
            patching.whileRunning = { awaitCancellation() }
            onNodeWithText("Setup.exe").performClick()
            onNodeWithText("Back up and start").performClick()
            onNodeWithText("I have closed it").performClick()
            onNodeWithText("Nothing changed").assertIsDisplayed()
        }

    @Test
    fun patchesCanOnlyBeInstalledWhereTheGameIsKnown() {
        patchingApp(WIDE) {
            open("Gamma")
            onNodeWithText("Install").assertDoesNotExist()
        }
        app(WIDE) {
            open("Beta")
            onNodeWithText("Install").assertDoesNotExist()
        }
    }

    @Test
    fun downloadsForGameNativeWithKeysOnly() {
        world.patches = mapOf("Gamma" to listOf(patch("r10", link = "https://github.com/me/patch"), patch("r11")))
        patchingApp(SMALL, setupWith(FileAccess.PRIVATE_GAMES)) { patching ->
            focusTile("Gamma")
            press(Key.Enter)
            onNodeWithText("Install from a file").assertDoesNotExist()
            pressUntilFocused(Key.DirectionDown, "Install")
            press(Key.Enter)
            onNodeWithText("Install with GameNative").assertIsDisplayed()
            onNodeWithText("Gamma - french.zip", substring = true).assertIsDisplayed()
            onNodeWithText("In GameNative, open Gamma.", substring = true).assertIsDisplayed()
            pressUntilFocused(Key.Tab, "Open GameNative")
            press(Key.Enter)
            assertEquals(listOf("GameNative"), world.opened)
            assertEquals(0, patching.installs.size)

            press(Key.Escape)
            onAllNodesWithText("Install")[1].performScrollTo().performClick()
            onNodeWithText("First download the patch from its site.", substring = true).assertIsDisplayed()
            onNodeWithText("Open the site").performClick()
            assertEquals("https://example.org/r11", world.opened.last())
        }
    }

    @Test
    fun explainsTheScriptForGameNative() {
        world.patches = mapOf("Gamma" to listOf(patch("r10", link = "https://github.com/me/patch")))
        patchingApp(SMALL, setupWith(FileAccess.ALLOWED)) { patching ->
            patching.canPrepare = true
            open("Gamma")
            onNodeWithText("Install").performScrollTo().performClick()
            onNodeWithText("choose “Open container”", substring = true).assertIsDisplayed()
            onNodeWithText("open D:, then VN Patches, then 1-Gamma", substring = true).assertIsDisplayed()
            onNodeWithText("Double-tap install.bat", substring = true).assertIsDisplayed()
            onNodeWithText("Open GameNative").performClick()
            assertEquals(listOf("GameNative"), world.opened)
        }
    }

    @Test
    fun offersGameNativeOnlyWhereItHelps() {
        fun count(
            game: String,
            access: FileAccess,
        ): Int {
            var count = 0
            patchingApp(WIDE, setupWith(access)) {
                open(game)
                count = onAllNodesWithText("Install").fetchSemanticsNodes().size
            }
            return count
        }
        world.patches = mapOf("Beta" to listOf(patch("r1")), "Gamma" to listOf(patch("r2")))
        assertEquals(1, count("Gamma", FileAccess.ALLOWED))
        assertEquals(1, count("Gamma", FileAccess.MISSING))
        assertEquals(0, count("Gamma", FileAccess.UNSUPPORTED))
        assertEquals(1, count("Beta", FileAccess.ALLOWED))
    }

    @Test
    fun tellsHowToMakePatchingPossible() {
        fun check(
            access: FileAccess,
            text: String,
            canAllow: Boolean = false,
        ) = patchingApp(SMALL, setupWith(access)) {
            open("Gamma")
            onNodeWithText(text, substring = true).assertIsDisplayed()
            if (canAllow) {
                onNodeWithText("Allow access").performClick()
                assertEquals(listOf("access"), world.opened)
            } else {
                onNodeWithText("Allow access").assertDoesNotExist()
            }
        }
        check(FileAccess.MISSING, "allow it access to all files", canAllow = true)
        check(FileAccess.ALLOWED, "on an SD card or USB drive")
        check(FileAccess.PRIVATE_GAMES, "keeps its games private")
        check(FileAccess.UNSUPPORTED, "Android 11")
    }

    @Test
    fun saysNothingAboutAccessWhereItIsNotNeeded() {
        val texts = listOf("Let this app install patches", "GameNative installs the patches of this game")
        patchingApp(SMALL, setupWith(FileAccess.ALLOWED)) {
            open("Beta")
            texts.forEach { onNodeWithText(it).assertDoesNotExist() }
            assertEquals(1, onAllNodesWithText("Install").fetchSemanticsNodes().size.coerceAtMost(1))
        }
        patchingApp(SMALL) {
            open("Gamma")
            texts.forEach { onNodeWithText(it).assertDoesNotExist() }
        }
    }

    @Test
    fun controllerAloneUpdatesTheApp() =
        listOf(WIDE, SMALL).forEach { size ->
            val updater = FakeUpdater()
            val downloaded = CompletableDeferred<Unit>()
            updater.whileDownloading = { downloaded.await() }
            world.updater = updater
            app(size, keysAreController = true) {
                onNodeWithText("Version 0.3.0 is out.").assertIsDisplayed()
                pressUntilFocused(Key.DirectionUp, "Update", "Later")
                pressUntilFocused(Key.DirectionLeft, "Update")
                press(Key.Enter)
                onNodeWithText("The app restarts by itself.", substring = true).assertIsDisplayed()
                assertEquals(0, updater.restarts)
                downloaded.complete(Unit)
                waitForIdle()
                assertEquals(1, updater.restarts)
            }
        }

    @Test
    fun anUpdateWaitsForThePatch() {
        val updater = FakeUpdater()
        val downloaded = CompletableDeferred<Unit>()
        updater.whileDownloading = { downloaded.await() }
        world.updater = updater
        patchingApp(WIDE) {
            onNodeWithText("Update").performClick()
            open("Beta")
            fromAFile()
            onNodeWithText("0.3.0", substring = true).assertDoesNotExist()
            downloaded.complete(Unit)
            waitForIdle()
            assertEquals(0, updater.restarts)
            onNodeWithText("Back").performClick()
            onNodeWithText("Version 0.3.0 is ready.").assertIsDisplayed()
            onNodeWithText("Restart").performClick()
            assertEquals(1, updater.restarts)
        }
    }

    @Test
    fun saysWhenAnUpdateFailsAndCanBePutOff() {
        val updater = FakeUpdater()
        updater.whileDownloading = { error("no connection") }
        world.updater = updater
        app(SMALL) {
            onNodeWithText("Update").performClick()
            onNodeWithText("The update did not work.", substring = true).assertIsDisplayed()
            onNodeWithText("Open the site").performClick()
            assertEquals(updater.page, world.opened.last())
            onNodeWithText("Later").performClick()
            onNodeWithText("Try again").assertDoesNotExist()
            assertEquals(0, updater.restarts)
        }
    }

    @Test
    fun theSystemMayAskBeforeAnUpdate() {
        val updater = FakeUpdater()
        updater.opensAgain = false
        val answer = CompletableDeferred<Unit>()
        updater.whileRestarting = {
            answer.await()
            throw UpdateRefused()
        }
        world.updater = updater
        app(SMALL) {
            onNodeWithText("Update").performClick()
            onNodeWithText("you can open it again", substring = true).assertIsDisplayed()
            // The question can disappear without an answer.
            onNodeWithText("Ask again").performClick()
            assertEquals(2, updater.restarts)
            answer.complete(Unit)
            waitForIdle()
            onNodeWithText("Version 0.3.0 is ready.").assertIsDisplayed()
            onNodeWithText("Install").performClick()
            assertEquals(3, updater.restarts)
        }
    }

    @Test
    fun looksForUpdatesInTheSettings() {
        val updater = FakeUpdater()
        updater.newer = null
        world.updater = updater
        app(WIDE) {
            onNodeWithText("is out", substring = true).assertDoesNotExist()
            onNodeWithText("Settings").performClick()
            onNodeWithText("Version 0.2.0").performScrollTo().assertIsDisplayed()
            onNodeWithText("Check for updates").performScrollTo().performClick()
            onNodeWithText("This is the newest version.").assertIsDisplayed()
            updater.newer = "0.3.0"
            onNodeWithText("Check for updates").performClick()
            onNodeWithText("Version 0.3.0 is out.").assertIsDisplayed()
        }
    }

    private fun ComposeUiTest.fromAFile() {
        onAllNodesWithText("More")[0].performClick()
        onNodeWithText("Install from a file").performScrollTo().performClick()
    }

    private fun manyGames() {
        world.detected = DetectionResult((10..49).map { InstalledGame(Store.STEAM, "$it", "Game $it") })
    }

    private fun setupWith(access: FileAccess) =
        GameNativeSetup({}, { world.opened += "GameNative" }, access, {
            world.opened +=
                "access"
        })

    private fun patchingApp(
        size: Size,
        gameNative: GameNativeSetup? = null,
        secondScreen: SecondScreenState = SecondScreenState.NONE,
        test: ComposeUiTest.(FakePatching) -> Unit,
    ) {
        val patching = FakePatching()
        world.patching = patching
        app(size, gameNative = gameNative, secondScreen = secondScreen) { test(patching) }
        world.patching = null
    }

    private val setup = GameNativeSetup({ world.opened += "picker" }, { world.opened += "GameNative" })

    private fun app(
        size: Size,
        keysAreController: Boolean = false,
        gameNative: GameNativeSetup? = null,
        openUri: (String) -> Unit = { world.opened += it },
        secondScreen: SecondScreenState = SecondScreenState.NONE,
        canPlay: Boolean = false,
        test: ComposeUiTest.() -> Unit,
    ) = runSkikoComposeUiTest(
        if (secondScreen == SecondScreenState.SHOWN) size.copy(width = size.width + LOWER_WIDTH) else size,
    ) {
        val model = world.model(CoroutineScope(Dispatchers.Unconfined))
        model.patching?.start()
        model.scan()
        model.updates?.check()
        val uriHandler =
            object : UriHandler {
                override fun openUri(uri: String) = openUri(uri)
            }
        setContent {
            CompositionLocalProvider(LocalUriHandler provides uriHandler) {
                Row {
                    Box(Modifier.width(size.width.dp)) {
                        App(model, keysAreController, gameNative, secondScreen, canPlay)
                    }
                    if (secondScreen == SecondScreenState.SHOWN) SecondScreen(model, gameNative)
                }
            }
        }
        test()
    }

    private fun ComposeUiTest.tile(title: String) = onNode(hasTestTag(GAME_TAG) and hasText(title))

    /** Shows the patches of the game. The first click may only select it. */
    private fun ComposeUiTest.open(title: String) {
        if (onAllNodesWithText("Back to library").fetchSemanticsNodes().isNotEmpty()) {
            onNodeWithText("Back to library").performScrollTo().performClick()
        }
        tile(title).performClick()
        if (onAllNodesWithText("Back to library").fetchSemanticsNodes().isEmpty()) tile(title).performClick()
    }

    private fun ComposeUiTest.details() =
        onNode(
            hasScrollToNodeAction() and
                androidx.compose.ui.test
                    .hasAnyDescendant(hasText("Options")),
        )

    private fun ComposeUiTest.press(key: Key) {
        onRoot().performKeyInput { pressKey(key) }
        waitForIdle()
    }

    private fun ComposeUiTest.pressUntilFocused(
        key: Key,
        vararg texts: String,
    ) {
        repeat(25) {
            if (texts.any { onAllNodes(isFocused() and hasText(it)).fetchSemanticsNodes().isNotEmpty() }) return
            press(key)
        }
        error("${texts.first()} never got the focus")
    }

    private fun ComposeUiTest.focusTile(title: String) {
        press(Key.DirectionDown)
        pressUntilFocused(Key.DirectionRight, title)
    }

    private companion object {
        val WIDE = Size(1280f, 800f)

        /** The top screen of the Thor, in density-independent pixels. */
        val SMALL = Size(960f, 540f)

        /** About the width of its lower screen. */
        const val LOWER_WIDTH = 620f
    }
}
