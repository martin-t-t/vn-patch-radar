package io.github.martintt.vnpatchradar.core

enum class Store {
    STEAM,
    GOG,
    EPIC,
    AMAZON,
    OTHER,
}

/**
 * A game found on the device.
 *
 * [storeId] is the public ID used by [store], such as a Steam app ID. It is null when the
 * launcher does not expose one, in which case the game can only be matched by hand.
 */
data class InstalledGame(
    val store: Store,
    val storeId: String?,
    val title: String,
)
