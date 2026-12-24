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

/**
 * The patches of the game that is selected in [App], for another display. They can be installed here too. It is only
 * used by touch.
 */
@Composable
fun SecondScreen(
    model: AppModel,
    gameNative: GameNativeSetup? = null,
) = AppTheme {
    val state by model.state.collectAsState()
    val links = rememberLinks()
    val patching = state.patching
    val patchingModel = model.patching
    val game = patching?.game ?: shownGame(state)
    Box(Modifier.fillMaxSize()) {
        Backdrop(game, state, Shade.ALL, patching?.step?.progress)
        Box(Modifier.fillMaxSize().safeDrawingPadding()) {
            when {
                patching != null && patchingModel != null -> {
                    PatchingScreen(
                        patching,
                        patchingModel,
                        onBack = { model.back() },
                        openGameNative = gameNative?.openGameNative,
                        openLink = { url ->
                            links.open(url)
                            patchingModel.openedPage(url)
                        },
                        play = null,
                        focusOnShow = false,
                    )
                }

                game == null -> {
                    EmptyMessage("No game selected", "Select a game on the other screen to see its patches here.")
                }

                else -> {
                    // Another game starts at the top again.
                    key(game.id) {
                        DetailsScreen(
                            game,
                            state,
                            remember(state) { today() },
                            detailsActions(model, links, gameNative, game),
                            focusOnShow = false,
                            onFocused = {},
                            outOfReach = outOfReach(model, gameNative, game),
                        )
                    }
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
}
