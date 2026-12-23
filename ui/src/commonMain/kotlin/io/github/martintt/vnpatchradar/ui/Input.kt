package io.github.martintt.vnpatchradar.ui

import androidx.compose.foundation.border
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp

/** What the user last used. It decides whether the focus and the button hints are shown. */
internal enum class InputMode {
    POINTER,
    KEYBOARD,

    /** A controller that sends its own buttons. */
    CONTROLLER,

    /** A controller that something else, such as Steam Input, turns into arrow keys, Enter and Escape. */
    CONTROLLER_AS_KEYS,
    ;

    val showsFocus get() = this != POINTER
}

internal val LocalInputMode = compositionLocalOf { InputMode.POINTER }

private val CONTROLLER_KEYS =
    setOf(
        Key.ButtonA,
        Key.ButtonB,
        Key.ButtonX,
        Key.ButtonY,
        Key.ButtonL1,
        Key.ButtonR1,
        Key.ButtonL2,
        Key.ButtonR2,
        Key.ButtonStart,
        Key.ButtonSelect,
    )

/** @param keysAreController true on devices without a keyboard, where a controller is mapped to keys. */
internal fun inputModeOf(
    event: KeyEvent,
    current: InputMode,
    keysAreController: Boolean,
): InputMode =
    when {
        event.key in CONTROLLER_KEYS -> InputMode.CONTROLLER

        // The D-pad of a controller sends the same keys as the arrows of a keyboard.
        current == InputMode.CONTROLLER && event.key.direction != null -> current

        keysAreController -> InputMode.CONTROLLER_AS_KEYS

        else -> InputMode.KEYBOARD
    }

internal val Key.direction: FocusDirection?
    get() =
        when (this) {
            Key.DirectionUp -> FocusDirection.Up
            Key.DirectionDown -> FocusDirection.Down
            Key.DirectionLeft -> FocusDirection.Left
            Key.DirectionRight -> FocusDirection.Right
            else -> null
        }

/** Calls [onUse] when the mouse is moved or clicked, or the screen is touched. */
internal fun Modifier.onPointerUse(onUse: () -> Unit): Modifier =
    pointerInput(Unit) {
        awaitPointerEventScope {
            var last: Offset? = null
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val position = event.changes.first().position
                // Compose also sends moves when the content moves under a resting mouse.
                val moved = event.type == PointerEventType.Move && last != null && last != position
                if (moved || event.type == PointerEventType.Press) onUse()
                last = position
            }
        }
    }

/** Outlines the element while it has the focus, unless the mouse or touch is used. Goes before `clickable`. */
internal fun Modifier.focusRing(
    shape: Shape = CornerShape,
    color: Color = Palette.accent,
): Modifier =
    composed {
        var focused by remember { mutableStateOf(false) }
        val visible = focused && LocalInputMode.current.showsFocus
        onFocusChanged { focused = it.isFocused }
            .then(if (visible) Modifier.border(3.dp, color, shape) else Modifier)
    }

internal data class Hint(
    val button: String,
    val action: String,
)

@Composable
internal fun hintsFor(
    state: AppState,
    isSetup: Boolean,
): List<Hint> {
    val confirm =
        when {
            state.matching != null || state.patching != null -> "Select"
            state.detailsOpen -> "Open"
            state.section == Section.SETTINGS -> "Change"
            state.section == Section.LIBRARY -> if (isSetup) "Select" else "View patches"
            else -> "Find on VNDB"
        }
    val isInside = state.detailsOpen || state.section != Section.LIBRARY || state.matching != null
    val canGoBack = state.patching?.let { !it.step.isBusy } ?: isInside
    val back = if (canGoBack) "Back" else null
    return when (LocalInputMode.current) {
        InputMode.CONTROLLER -> {
            listOfNotNull(
                Hint("A", confirm),
                back?.let { Hint("B", it) },
                Hint("Y", "Scan again"),
                Hint("L1 R1", "Switch section"),
            )
        }

        InputMode.CONTROLLER_AS_KEYS -> {
            listOfNotNull(Hint("A", confirm), back?.let { Hint("B", it) })
        }

        else -> {
            emptyList()
        }
    }
}
