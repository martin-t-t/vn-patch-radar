package io.github.martintt.vnpatchradar.android

import android.app.Presentation
import android.content.Intent
import android.hardware.display.DisplayManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Display
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import io.github.martintt.vnpatchradar.ui.AppModel
import io.github.martintt.vnpatchradar.ui.GameNativeSetup
import io.github.martintt.vnpatchradar.ui.SecondScreen
import io.github.martintt.vnpatchradar.ui.SecondScreenState
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.receiveAsFlow

/** Shows [SecondScreen] on the other display of devices that have two, such as the lower one of the Ayn Thor. */
internal class SecondDisplay(
    private val activity: ComponentActivity,
    private val model: AppModel,
    private val gameNative: () -> GameNativeSetup,
) {
    var state by mutableStateOf(SecondScreenState.NONE)
        private set

    private val displays = activity.getSystemService(DisplayManager::class.java)
    private var presentation: Presentation? = null

    /** The display that is used, or null. */
    val displayId get() = presentation?.display?.displayId
    private val changes = Channel<Unit>(Channel.CONFLATED)

    private val listener =
        object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) = onChange()

            override fun onDisplayRemoved(displayId: Int) = onChange()

            override fun onDisplayChanged(displayId: Int) = onChange()
        }

    private fun onChange() {
        changes.trySend(Unit)
    }

    /** Keeps the other display up to date until it is cancelled. To be called while the activity is visible. */
    suspend fun run() {
        displays.registerDisplayListener(listener, Handler(Looper.getMainLooper()))
        try {
            val wanted = model.state.map { it.settings.useSecondScreen }.distinctUntilChanged()
            combine(wanted, changes.receiveAsFlow().onStart { emit(Unit) }) { use, _ -> use }.collectLatest { use ->
                // Android can refuse the window while the activity is still starting.
                var wait = FIRST_WAIT_MS
                while (!update(use) && wait <= LAST_WAIT_MS) {
                    delay(wait)
                    wait *= 2
                }
            }
        } finally {
            displays.unregisterDisplayListener(listener)
            hide()
            // The state stays, so that the activity looks the same when it comes back.
        }
    }

    /** Returns false when the window was refused. */
    private fun update(use: Boolean): Boolean {
        val display = findDisplay()
        val current = presentation
        if (use && display != null && current?.isShowing == true && current.display.displayId == display.displayId) {
            return true
        }
        hide()
        val shown = use && display != null && show(display)
        state =
            when {
                shown -> SecondScreenState.SHOWN
                display != null -> SecondScreenState.UNUSED
                else -> SecondScreenState.NONE
            }
        return shown || !use || display == null
    }

    private fun findDisplay(): Display? {
        val own = ContextCompat.getDisplayOrDefault(activity).displayId
        return displays.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION).firstOrNull {
            it.isValid && it.displayId != own && it.name !in NOT_SCREENS
        }
    }

    private fun show(display: Display): Boolean {
        val next = SecondScreenPresentation(activity, display, model, gameNative)
        return try {
            next.show()
            // Android closes it by itself when the display changes.
            next.setOnDismissListener { onChange() }
            presentation = next
            true
        } catch (e: WindowManager.InvalidDisplayException) {
            Log.w(TAG, "The second screen cannot be used", e)
            false
        } catch (e: WindowManager.BadTokenException) {
            Log.w(TAG, "The second screen cannot be used yet", e)
            false
        }
    }

    private fun hide() {
        presentation?.setOnDismissListener(null)
        presentation?.dismiss()
        presentation = null
    }

    private companion object {
        const val TAG = "SecondDisplay"
        const val FIRST_WAIT_MS = 50L
        const val LAST_WAIT_MS = 1600L

        /** Displays that some devices and screen recorders add, which nobody can see. */
        val NOT_SCREENS = setOf("HiddenDisplay", "WebRTC_ScreenCapture")
    }
}

private class SecondScreenPresentation(
    private val activity: ComponentActivity,
    display: Display,
    private val model: AppModel,
    private val gameNative: () -> GameNativeSetup,
) : Presentation(activity, display) {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val window = checkNotNull(window)
        // It takes touches, but leaves the controller and the keyboard to the activity.
        window.addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
        // Compose looks for these, which only an activity has by itself.
        window.decorView.setViewTreeLifecycleOwner(activity)
        window.decorView.setViewTreeViewModelStoreOwner(activity)
        window.decorView.setViewTreeSavedStateRegistryOwner(activity)
        setContentView(
            ComposeView(context).apply {
                setContent {
                    CompositionLocalProvider(LocalUriHandler provides links) { SecondScreen(model, gameNative()) }
                }
            },
        )
    }

    /** Opens links on the screen of the activity, because only an activity may start another one. */
    private val links =
        object : UriHandler {
            override fun openUri(uri: String) = activity.startActivity(Intent(Intent.ACTION_VIEW, uri.toUri()))
        }
}
