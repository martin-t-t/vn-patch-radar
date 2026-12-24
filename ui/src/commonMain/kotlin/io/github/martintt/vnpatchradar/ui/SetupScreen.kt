package io.github.martintt.vnpatchradar.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.martintt.vnpatchradar.core.DetectionProblem

/**
 * What the device offers to connect GameNative.
 *
 * @property openGameNative null when GameNative is not installed.
 * @property fileAccess whether this app can get to the files of games, to install patches.
 * @property allowFileAccess opens the system setting for that.
 */
class GameNativeSetup(
    val chooseFolder: () -> Unit,
    val openGameNative: (() -> Unit)?,
    val fileAccess: FileAccess = FileAccess.UNSUPPORTED,
    val allowFileAccess: () -> Unit = {},
)

enum class FileAccess {
    ALLOWED,

    /** The user has not allowed it. */
    MISSING,

    /** This edition of GameNative keeps all games private, and could not read files from another app. */
    PRIVATE_GAMES,

    /** Android is too old. */
    UNSUPPORTED,
}

private val FOLDER_PROBLEMS =
    setOf(DetectionProblem.FolderNotChosen, DetectionProblem.FolderAccessLost, DetectionProblem.FolderEmpty)

internal fun needsSetup(state: AppState) = state.detectionProblems.any { it in FOLDER_PROBLEMS }

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SetupScreen(
    state: AppState,
    setup: GameNativeSetup,
    onScan: () -> Unit,
) = Column(
    verticalArrangement = Arrangement.spacedBy(10.dp),
    modifier =
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = margin, vertical = 20.dp)
            .widthIn(max = 860.dp),
) {
    Heading("Connect GameNative")
    Text(
        "GameNative keeps its games private, but it can share a list of them through a folder.",
        style = Type.body,
        color = Palette.muted,
    )
    problemMessages(state).forEach { Notice(it) }
    if (setup.openGameNative == null) Notice("GameNative is not installed on this device.")
    Step(
        1,
        "In GameNative's settings, open Frontend Sync",
        "It is one of the interface settings.",
    )
    Step(
        2,
        "Choose a folder for Steam, then confirm with OK",
        "Make a new folder for it, for example “VN list”. Use the same one for GOG, Epic Games and Amazon.",
    )
    Step(3, "Choose the same folder here", "This app only reads the list from it.")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        setup.openGameNative?.let { ActionButton("Open GameNative", it) }
        ActionButton("Choose the folder", setup.chooseFolder, main = true)
        if (DetectionProblem.FolderNotChosen !in state.detectionProblems) {
            ActionButton(if (state.scanning) "Scanning" else "Scan again", onScan, enabled = !state.scanning)
        }
    }
}

@Composable
private fun Step(
    number: Int,
    title: String,
    text: String,
) = Row(
    horizontalArrangement = Arrangement.spacedBy(14.dp),
    modifier = Modifier.fillMaxWidth().background(Palette.surface, CornerShape).padding(14.dp),
) {
    Text("$number", style = Type.heading, color = Palette.text)
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, style = Type.strong, color = Palette.text)
        Text(text, style = Type.body, color = Palette.muted)
    }
}
