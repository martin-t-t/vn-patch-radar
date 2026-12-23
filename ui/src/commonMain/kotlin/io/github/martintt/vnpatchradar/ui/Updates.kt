package io.github.martintt.vnpatchradar.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Finds and installs new versions of this app. */
interface AppUpdater {
    /** The version that runs now. */
    val version: String

    /** Where the user can download the app. */
    val page: String

    /** Returns the newest version, or null when this is the newest. */
    suspend fun findNewer(): String?

    /** Downloads the version that was found last. The progress goes from 0 to 1. */
    suspend fun download(onProgress: (Float) -> Unit)

    /** False where the user has to open the app again after an update. */
    val opensAgain: Boolean get() = true

    /**
     * Closes the app, installs what was downloaded and starts the app again.
     *
     * @throws UpdateRefused when the user said no to a question of the system.
     */
    suspend fun restart()
}

class UpdateRefused : Exception("The user did not want the update")

enum class UpdateStep { OFFERED, DOWNLOADING, READY, RESTARTING, FAILED }

data class AvailableUpdate(
    val version: String,
    val step: UpdateStep = UpdateStep.OFFERED,
    val progress: Float = 0f,
)

/** What came out of looking for a new version because the user asked for it. */
enum class UpdateCheck { CHECKING, NEWEST, FAILED }

/** The part of [AppModel] that keeps the app itself up to date. */
class UpdateModel internal constructor(
    private val updater: AppUpdater,
    private val state: MutableStateFlow<AppState>,
    private val scope: CoroutineScope,
) {
    val version get() = updater.version
    val page get() = updater.page
    internal val opensAgain get() = updater.opensAgain

    private var work: Job? = null

    /** @param asked whether the user wants to know the outcome, even when there is nothing new. */
    fun check(asked: Boolean = false) {
        if (work?.isActive == true) return
        if (asked) state.update { it.copy(updateCheck = UpdateCheck.CHECKING) }
        work =
            scope.launch {
                val outcome =
                    try {
                        val newer = updater.findNewer()
                        if (newer != null) state.update { it.copy(update = AvailableUpdate(newer)) }
                        UpdateCheck.NEWEST.takeIf { newer == null }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        UpdateCheck.FAILED
                    }
                if (asked) state.update { it.copy(updateCheck = outcome) }
            }
    }

    /** Downloads the new version and restarts the app, unless the user began to patch a game meanwhile. */
    fun install() {
        val update = state.value.update ?: return
        // The question of the system may be gone without an answer.
        if (update.step == UpdateStep.RESTARTING && !updater.opensAgain) work?.cancel()
        if (work?.isActive == true) return
        if (update.step == UpdateStep.READY || update.step == UpdateStep.RESTARTING) {
            work = scope.launch { restart() }
            return
        }
        show { it.copy(step = UpdateStep.DOWNLOADING, progress = 0f) }
        work =
            scope.launch {
                try {
                    updater.download { progress -> show { it.copy(progress = progress) } }
                    if (state.value.patching == null) restart() else show { it.copy(step = UpdateStep.READY) }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    show { it.copy(step = UpdateStep.FAILED) }
                }
            }
    }

    private suspend fun restart() {
        show { it.copy(step = UpdateStep.RESTARTING) }
        try {
            updater.restart()
        } catch (e: CancellationException) {
            throw e
        } catch (_: UpdateRefused) {
            show { it.copy(step = UpdateStep.READY) }
        } catch (_: Exception) {
            show { it.copy(step = UpdateStep.FAILED) }
        }
    }

    /** Hides the offer until the app starts again. */
    fun dismiss() = state.update { it.copy(update = null) }

    private fun show(change: (AvailableUpdate) -> AvailableUpdate) =
        state.update { it.copy(update = it.update?.let(change)) }
}

private fun updateText(
    update: AvailableUpdate,
    opensAgain: Boolean,
): String {
    val version = "Version ${update.version}"
    return when (update.step) {
        UpdateStep.OFFERED -> "$version is out."
        UpdateStep.DOWNLOADING if opensAgain -> "Getting version ${update.version}. The app restarts by itself."
        UpdateStep.DOWNLOADING -> "Getting version ${update.version}. Then your device may ask you to confirm it."
        UpdateStep.READY -> "$version is ready."
        UpdateStep.RESTARTING if opensAgain -> "Restarting."
        UpdateStep.RESTARTING -> "Installing. The app closes, then you can open it again."
        UpdateStep.FAILED -> "The update did not work. Your version is still there."
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun UpdateBar(
    update: AvailableUpdate,
    model: UpdateModel,
    openLink: (String) -> Unit,
) = Column(
    verticalArrangement = Arrangement.spacedBy(8.dp),
    modifier = Modifier.fillMaxWidth().background(Palette.raised).padding(horizontal = 24.dp, vertical = 10.dp),
) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            updateText(update, model.opensAgain),
            style = Type.strong,
            color = Palette.text,
            modifier = Modifier.weight(1f),
        )
        when (update.step) {
            UpdateStep.OFFERED -> {
                ActionButton("Update", model::install, main = true)
                ActionButton("Later", model::dismiss)
            }

            UpdateStep.READY -> {
                ActionButton(if (model.opensAgain) "Restart" else "Install", model::install, main = true)
            }

            UpdateStep.FAILED -> {
                ActionButton("Try again", model::install, main = true)
                ActionButton("Open the site", { openLink(model.page) })
                ActionButton("Later", model::dismiss)
            }

            UpdateStep.RESTARTING -> {
                if (!model.opensAgain) ActionButton("Ask again", model::install)
            }

            UpdateStep.DOWNLOADING -> {}
        }
    }
    if (update.step == UpdateStep.DOWNLOADING) Progress(update.progress)
}
