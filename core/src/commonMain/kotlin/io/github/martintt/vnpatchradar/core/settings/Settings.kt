package io.github.martintt.vnpatchradar.core.settings

import kotlinx.serialization.Serializable

/**
 * @property languages VNDB codes of the languages whose patches come first.
 * @property showAdult shows restoration patches, other adult patches that are not translations, and adult covers.
 * @property useSecondScreen shows the patches on the second screen of devices that have one.
 * @property libraryGrid shows all games of the library at once, instead of one row.
 * @property installedElsewhere the patches that a game has without this app having installed them, see [markOf].
 */
@Serializable
data class Settings(
    val languages: Set<String>,
    val showMachineTranslations: Boolean = true,
    val showAdult: Boolean = false,
    val useSecondScreen: Boolean = true,
    val libraryGrid: Boolean = false,
    val installedElsewhere: Set<String> = emptySet(),
) {
    companion object {
        /** How a patch of a game is written in [installedElsewhere]. */
        fun markOf(
            gameKey: String,
            patchId: String,
        ) = "$gameKey $patchId"
    }
}

interface SettingsStore {
    fun load(): Settings

    fun save(settings: Settings)
}
