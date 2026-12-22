package io.github.martintt.vnpatchradar.core.settings

import kotlinx.serialization.Serializable

/**
 * @property languages VNDB codes of the languages whose patches come first.
 * @property showAdult shows restoration patches, other adult patches that are not translations, and adult covers.
 */
@Serializable
data class Settings(
    val languages: Set<String>,
    val showMachineTranslations: Boolean = true,
    val showAdult: Boolean = false,
)

interface SettingsStore {
    fun load(): Settings

    fun save(settings: Settings)
}
