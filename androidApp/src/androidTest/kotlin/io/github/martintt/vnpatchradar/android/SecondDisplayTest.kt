package io.github.martintt.vnpatchradar.android

import android.os.ParcelFileDescriptor
import android.view.KeyEvent
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.printToString
import androidx.lifecycle.Lifecycle
import androidx.test.platform.app.InstrumentationRegistry
import io.github.martintt.vnpatchradar.ui.GAME_TAG
import io.github.martintt.vnpatchradar.ui.SecondScreenState
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import kotlin.test.assertEquals

/** Uses the simulated display from Android's developer options, with the size of the lower screen of the Ayn Thor. */
class SecondDisplayTest {
    @get:Rule(order = 0)
    val freshApp =
        object : ExternalResource() {
            override fun before() = instrumentation.runOnMainSync { app.reset() }
        }

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val app get() = instrumentation.targetContext.applicationContext as TestApplication
    private val model get() = app.model

    @Before
    fun connect() {
        shell("settings put global overlay_display_devices 1240x1080/320")
        waitFor(SecondScreenState.SHOWN)
        waitUntil("the library") { compose.onAllNodes(isTile("Beta")).fetchSemanticsNodes().isNotEmpty() }
    }

    @After
    fun disconnect() {
        shell("settings delete global overlay_display_devices")
    }

    @Test
    fun controllerSelectionShowsPatchesAndTouchLeavesItTheFocus() {
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        waitForText("Patch for Alpha")
        // The text is known before it is drawn.
        Thread.sleep(1000)
        shell("screencap -p /data/local/tmp/second-display.png")
        shell("screencap -d ${compose.activity.secondDisplay.displayId} -p /data/local/tmp/second-display-lower.png")

        compose.onNodeWithText("More").performClick()
        waitForText("QR code")

        // A real touch, which Android itself sends to the window.
        val display = compose.activity.secondDisplay.displayId
        val button =
            compose
                .onNodeWithText("QR code")
                .fetchSemanticsNode()
                .boundsInWindow.center
        shell("input -d $display tap ${button.x.toInt()} ${button.y.toInt()}")
        waitForText("Open on your phone")
        compose.onNodeWithText("Close").performClick()

        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        waitForText("Patch for Beta")
        tile("Beta").assertIsFocused()
        compose.onNodeWithText("Back to library").assertDoesNotExist()

        press(KeyEvent.KEYCODE_BUTTON_A)
        waitForText("Back to library")
    }

    @Test
    fun touchSelectsWithoutLeavingTheLibrary() {
        tile("Beta").performClick()
        waitForText("Patch for Beta")
        tile("Alpha").assertExists()
    }

    @Test
    fun selectionOutlivesSleepDisplayChangesAndNewActivity() {
        tile("Beta").performClick()
        waitForText("Patch for Beta")

        press(KeyEvent.KEYCODE_SLEEP)
        waitUntil("sleep") { compose.activityRule.scenario.state == Lifecycle.State.CREATED }
        press(KeyEvent.KEYCODE_WAKEUP)
        shell("wm dismiss-keyguard")
        waitUntil("waking up") { compose.activityRule.scenario.state == Lifecycle.State.RESUMED }
        waitForText("Patch for Beta")

        shell("settings delete global overlay_display_devices")
        waitFor(SecondScreenState.NONE)
        tile("Beta").assertExists()
        shell("settings put global overlay_display_devices 1080x1240/320")
        waitFor(SecondScreenState.SHOWN)
        waitForText("Patch for Beta")

        compose.activityRule.scenario.recreate()
        waitFor(SecondScreenState.SHOWN)
        waitForText("Patch for Beta")
    }

    @Test
    fun canBeTurnedOff() {
        tile("Beta").performClick()
        waitForText("Patch for Beta")
        compose.onNodeWithText("Settings").performClick()
        compose.onNodeWithText("Use both screens").performClick()
        waitFor(SecondScreenState.UNUSED)
        waitUntil("no patches") { compose.onAllNodesWithText("Patch for Beta").fetchSemanticsNodes().isEmpty() }
        assertEquals(false, model.state.value.settings.useSecondScreen)
    }

    private fun tile(title: String) = compose.onNode(isTile(title))

    private fun isTile(title: String) = hasTestTag(GAME_TAG) and hasText(title)

    private fun waitFor(state: SecondScreenState) =
        waitUntil("second screen $state") { compose.activity.secondDisplay.state == state }

    private fun waitForText(text: String) =
        waitUntil(text) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    private fun waitUntil(
        what: String,
        condition: () -> Boolean,
    ) = try {
        compose.waitUntil(timeoutMillis = 15_000, condition)
    } catch (e: ComposeTimeoutException) {
        shell("screencap -p /data/local/tmp/failure.png")
        val shown = compose.onAllNodes(isRoot()).printToString()
        val state =
            "${compose.activityRule.scenario.state}, ${compose.activity.secondDisplay.state}, ${model.state.value}"
        throw AssertionError("Never saw: $what\n$state\n$shown", e)
    }

    private fun press(key: Int) = shell("input keyevent $key")

    private fun shell(command: String) {
        val output = instrumentation.uiAutomation.executeShellCommand(command)
        ParcelFileDescriptor.AutoCloseInputStream(output).use { it.readBytes() }
    }
}
