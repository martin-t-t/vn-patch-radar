package io.github.martintt.vnpatchradar.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Covers the [app] while it is drawn for the first time, which takes too long to look smooth. */
@Composable
fun Opening(
    model: AppModel,
    app: @Composable () -> Unit,
) = Box(Modifier.fillMaxSize()) {
    app()
    var isOpen by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        // A first scan can take long, and the app says so itself.
        launch {
            delay(LONGEST_MS)
            isOpen = true
        }
        model.state.first { it.library.isNotEmpty() || !it.scanning }
        awaitSmoothFrames()
        isOpen = true
    }
    if (!isOpen) {
        Box(
            contentAlignment = Alignment.Center,
            // Keeps clicks away from what cannot be seen yet.
            modifier = Modifier.fillMaxSize().background(Palette.background).pointerInput(Unit) {},
        ) { Text(APP_NAME, style = Type.title, color = Palette.text) }
    }
}

private suspend fun awaitSmoothFrames() {
    var last = withFrameNanos { it }
    var smooth = 0
    while (smooth < SMOOTH_FRAMES) {
        val now = withFrameNanos { it }
        smooth = if (now - last < SMOOTH_NANOS) smooth + 1 else 0
        last = now
    }
}

private const val LONGEST_MS = 1500L
private const val SMOOTH_FRAMES = 6
private const val SMOOTH_NANOS = 30_000_000L
