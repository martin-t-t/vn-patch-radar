package io.github.martintt.vnpatchradar.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler

internal data class QrCode(
    val url: String,
    val message: String? = null,
)

/** Opens links in the browser, or as a QR code when there is none. */
@Stable
internal class Links(
    private val uriHandler: UriHandler,
) {
    var qr by mutableStateOf<QrCode?>(null)
        private set

    fun open(url: String) {
        try {
            uriHandler.openUri(url)
        } catch (_: Exception) {
            // Which exception it is depends on the platform.
            qr = QrCode(url, "No browser could be opened on this device.")
        }
    }

    fun showQr(url: String) {
        qr = QrCode(url)
    }

    fun closeQr() {
        qr = null
    }
}

@Composable
internal fun rememberLinks(): Links {
    val uriHandler = LocalUriHandler.current
    return remember(uriHandler) { Links(uriHandler) }
}
