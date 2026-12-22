package io.github.martintt.vnpatchradar.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier

enum class SecondScreenState {
    /** The device has one screen. */
    NONE,

    /** There is another screen, but this app does not use it. */
    UNUSED,

    /** The other screen shows [SecondScreen]. */
    SHOWN,
}

/** The patches of the game that is selected in [App], for another display. It is only used by touch. */
@Composable
fun SecondScreen(model: AppModel) =
    AppTheme {
        val state by model.state.collectAsState()
        val links = rememberLinks()
        val game = state.library.find { it.id == state.selectedId }
        Box(Modifier.fillMaxSize().background(Palette.surface).safeDrawingPadding()) {
            if (game == null) {
                EmptyMessage("No game selected", "Select a game on the other screen to see its patches here.")
            } else {
                // Another game starts at the top again.
                key(game.id) {
                    DetailsScreen(
                        game,
                        state,
                        remember(state) { today() },
                        DetailsActions(
                            links::open,
                            links::showQr,
                            back = null,
                            changeMatch = model::startMatching,
                            removeMatch = model::forget,
                        ),
                        focusOnShow = false,
                        onFocused = {},
                    )
                }
            }
            // Not a dialog, because Android does not allow those above this kind of window.
            links.qr?.let {
                Box(
                    Modifier.fillMaxSize().background(Palette.background).verticalScroll(rememberScrollState()),
                    contentAlignment = Alignment.Center,
                ) { QrCard(it.url, it.message, links::closeQr) }
            }
        }
    }
