package io.github.martintt.vnpatchradar.desktop

import kotlin.test.Test
import kotlin.test.assertEquals

class MainTest {
    @Test
    fun windowMatchesSteamDeckAspectRatio() {
        assertEquals(16f / 10f, STEAM_DECK_SIZE.width / STEAM_DECK_SIZE.height)
    }
}
