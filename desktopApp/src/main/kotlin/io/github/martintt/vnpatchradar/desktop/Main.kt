package io.github.martintt.vnpatchradar.desktop

import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import io.github.martintt.vnpatchradar.ui.APP_NAME
import io.github.martintt.vnpatchradar.ui.App

/** Native resolution of the Steam Deck screen. */
internal val STEAM_DECK_SIZE = DpSize(1280.dp, 800.dp)

fun main() =
    application {
        Window(
            onCloseRequest = ::exitApplication,
            state = rememberWindowState(size = STEAM_DECK_SIZE),
            title = APP_NAME,
        ) {
            App()
        }
    }
