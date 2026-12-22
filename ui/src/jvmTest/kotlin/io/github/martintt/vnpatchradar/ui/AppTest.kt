package io.github.martintt.vnpatchradar.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runSkikoComposeUiTest
import io.github.martintt.vnpatchradar.core.DetectionProblem
import io.github.martintt.vnpatchradar.core.DetectionResult
import io.github.martintt.vnpatchradar.core.vndb.VndbException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class AppTest {
    private val world = FakeWorld()

    @Test
    fun wideWindowShowsLibraryAndPatchesTogether() =
        app(WIDE) {
            tile("Alpha").performClick()
            onNodeWithText("Patch r20").assertDoesNotExist()
            tile("Beta").performClick()

            onNodeWithText("Patch r10").assertIsDisplayed()
            tile("Alpha").assertIsDisplayed()
            tile("Gamma").assertIsDisplayed()
            onNodeWithText("Back to library").assertDoesNotExist()
        }

    @Test
    fun smallWindowShowsPatchesOnTheirOwnScreen() =
        app(SMALL) {
            onNodeWithText("Patch r10").assertDoesNotExist()
            tile("Beta").performClick()
            onNodeWithText("Patch r10").assertIsDisplayed()
            tile("Alpha").assertDoesNotExist()

            onNodeWithText("Back to library").performClick()
            tile("Alpha").assertIsDisplayed()
        }

    @Test
    fun adultPatchesAreHiddenAndCountedUntilTurnedOn() =
        app(WIDE) {
            tile("Beta").performClick()
            details().performScrollToNode(hasText("Hidden: 1 patch with adult content", substring = true))
            onNodeWithText("Patch r12").assertDoesNotExist()

            onNodeWithText("Settings").performClick()
            onNodeWithText("Restoration / 18+ patches").performClick()
            assertEquals(true, world.saved?.showAdult)
            onNodeWithText("Library").performClick()

            details().performScrollToNode(hasText("Patch r12"))
            onNodeWithText("Hidden", substring = true).assertDoesNotExist()
        }

    @Test
    fun otherLanguagesAreShownOnRequest() =
        app(WIDE) {
            tile("Alpha").performClick()
            onNodeWithText("No patch in French.").assertIsDisplayed()
            onNodeWithText("Show 1 patch in other languages").performClick()
            onNodeWithText("Patch r20").assertIsDisplayed()
        }

    @Test
    fun searchesByTitle() =
        app(WIDE) {
            onNodeWithText("Search your games").performTextInput("gam")
            tile("Gamma").assertIsDisplayed()
            tile("Beta").assertDoesNotExist()
        }

    @Test
    fun filtersOnYourLanguages() =
        app(WIDE) {
            onNodeWithText("Show: all games").performClick()
            tile("Beta").assertIsDisplayed()
            tile("Alpha").assertDoesNotExist()
        }

    @Test
    fun linksOpenInTheBrowserOrAsQrCode() =
        app(WIDE) {
            tile("Beta").performClick()
            onAllNodesWithText("Open patch page")[0].performClick()
            assertEquals(listOf("https://example.org/r10"), world.opened)

            onAllNodesWithText("QR code")[0].performClick()
            onNode(hasContentDescription("QR code for https://example.org/r10")).assertIsDisplayed()
            onNodeWithText("Close").performClick()
            onNodeWithText("Close").assertDoesNotExist()
        }

    @Test
    fun showsTheQrCodeWhenNoBrowserOpens() =
        app(WIDE, openUri = { error("no browser") }) {
            tile("Beta").performClick()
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
                val first = if (size == WIDE) "Game on VNDB" else "Back to library"
                onNodeWithText(first).assertIsFocused()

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
            onNodeWithText("Search your games").performClick()
            press(Key.DirectionDown)
            // The buttons wrap below the field at this width.
            onNode(isFocused() and hasText("Sort", substring = true)).assertExists()
            press(Key.DirectionDown)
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
            pressUntilFocused(Key.DirectionDown, "Choose the folder")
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

    private val setup = GameNativeSetup({ world.opened += "picker" }, { world.opened += "GameNative" })

    private fun app(
        size: Size,
        keysAreController: Boolean = false,
        gameNative: GameNativeSetup? = null,
        openUri: (String) -> Unit = { world.opened += it },
        test: ComposeUiTest.() -> Unit,
    ) = runSkikoComposeUiTest(size) {
        val model = world.model(CoroutineScope(Dispatchers.Unconfined))
        model.scan()
        val uriHandler =
            object : UriHandler {
                override fun openUri(uri: String) = openUri(uri)
            }
        setContent {
            CompositionLocalProvider(LocalUriHandler provides uriHandler) { App(model, keysAreController, gameNative) }
        }
        test()
    }

    private fun ComposeUiTest.tile(title: String) =
        onNode(hasClickAction() and hasText(title) and hasText("in all", substring = true))

    private fun ComposeUiTest.details() =
        onNode(
            hasScrollToNodeAction() and
                androidx.compose.ui.test
                    .hasAnyDescendant(hasText("Game on VNDB")),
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

    private fun ComposeUiTest.focusTile(title: String) = pressUntilFocused(Key.Tab, title)

    private companion object {
        val WIDE = Size(1280f, 800f)

        /** The top screen of the Thor, in density-independent pixels. */
        val SMALL = Size(960f, 540f)
    }
}
