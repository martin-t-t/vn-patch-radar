package io.github.martintt.vnpatchradar.desktop

import io.github.martintt.vnpatchradar.core.DetectionResult
import io.github.martintt.vnpatchradar.core.GameDetector
import io.github.martintt.vnpatchradar.core.InstalledGame
import io.github.martintt.vnpatchradar.core.Store
import io.github.martintt.vnpatchradar.ui.AppModel
import io.github.martintt.vnpatchradar.ui.Section
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/**
 * Opens the app with games that are not there, shows its screens, and stops. Java records which classes that needs, so
 * that the packaged app starts faster. See `desktopApp/build.gradle.kts`.
 */
internal const val REHEARSE = "--rehearse"

internal val rehearsalGames =
    GameDetector {
        val games = listOf("702050" to "Saya no Uta", "324160" to "CLANNAD", "413150" to "Stardew Valley")
        DetectionResult(games.map { (id, title) -> InstalledGame(Store.STEAM, id, title) })
    }

/** Works without a connection too, but then fewer classes are used. */
internal suspend fun rehearse(model: AppModel) {
    withTimeoutOrNull(30.seconds) { model.state.first { !it.scanning } }
    delay(2.seconds)
    val games =
        model.state.value.library
            .map { it.id }
    for (grid in listOf(false, true)) {
        model.changeSettings { it.copy(libraryGrid = grid) }
        for (game in games) {
            model.select(game)
            delay(STEP)
            model.open(game)
            delay(STEP)
            model.back()
        }
        delay(STEP)
    }
    for (section in Section.entries) {
        model.show(section)
        delay(STEP)
    }
}

private val STEP = 400.milliseconds
