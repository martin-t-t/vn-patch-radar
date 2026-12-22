package io.github.martintt.vnpatchradar.core.settings

import io.github.martintt.vnpatchradar.core.db.PatchRadarDatabase
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** @param defaultLanguage VNDB code of the language to start with, see [vndbLanguage]. */
class DatabaseSettingsStore(
    database: PatchRadarDatabase,
    private val defaultLanguage: String,
) : SettingsStore {
    private val queries = database.settingsQueries

    override fun load(): Settings =
        try {
            queries.select().executeAsOneOrNull()?.let { json.decodeFromString<Settings>(it) }
        } catch (_: SerializationException) {
            null
        } ?: Settings(languages = setOf(defaultLanguage))

    override fun save(settings: Settings) {
        queries.replace(json.encodeToString(settings))
    }

    private companion object {
        val json =
            Json {
                ignoreUnknownKeys = true
                encodeDefaults = true
            }
    }
}

/** Turns a system language and country, such as `pt` and `BR`, into the code VNDB uses. */
fun vndbLanguage(
    language: String,
    country: String,
): String =
    when (language) {
        "zh" -> if (country in setOf("TW", "HK", "MO")) "zh-Hant" else "zh-Hans"
        "pt" -> if (country == "PT") "pt-pt" else "pt-br"
        "nb", "nn" -> "no"
        "iw" -> "he"
        "in" -> "id"
        "" -> "en"
        else -> language
    }
