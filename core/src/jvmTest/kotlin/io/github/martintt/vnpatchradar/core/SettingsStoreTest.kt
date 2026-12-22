package io.github.martintt.vnpatchradar.core

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import io.github.martintt.vnpatchradar.core.db.PatchRadarDatabase
import io.github.martintt.vnpatchradar.core.settings.DatabaseSettingsStore
import io.github.martintt.vnpatchradar.core.settings.Settings
import io.github.martintt.vnpatchradar.core.settings.vndbLanguage
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

class SettingsStoreTest {
    private val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).also { PatchRadarDatabase.Schema.create(it) }
    private val database = PatchRadarDatabase(driver)
    private val store = DatabaseSettingsStore(database, defaultLanguage = "fr")

    @AfterTest
    fun close() = driver.close()

    @Test
    fun startsWithTheSystemLanguageAndNoAdultPatches() =
        assertEquals(Settings(setOf("fr"), showMachineTranslations = true, showAdult = false), store.load())

    @Test
    fun keepsChanges() {
        val changed = Settings(setOf("en", "de"), showMachineTranslations = false, showAdult = true)
        store.save(Settings(emptySet()))
        store.save(changed)

        assertEquals(changed, DatabaseSettingsStore(database, "fr").load())
    }

    @Test
    fun readsSettingsOfOlderVersions() {
        database.settingsQueries.replace("""{"languages":["de"],"showMachineTranslations":false,"showAdult":true}""")

        assertEquals(Settings(setOf("de"), false, showAdult = true, useSecondScreen = true), store.load())
    }

    @Test
    fun startsAgainWhenSettingsCannotBeRead() {
        database.settingsQueries.replace("damaged")

        assertEquals(Settings(setOf("fr")), store.load())
    }

    @Test
    fun convertsSystemLanguages() {
        assertEquals("fr", vndbLanguage("fr", "CA"))
        assertEquals("pt-br", vndbLanguage("pt", "BR"))
        assertEquals("pt-pt", vndbLanguage("pt", "PT"))
        assertEquals("zh-Hant", vndbLanguage("zh", "TW"))
        assertEquals("zh-Hans", vndbLanguage("zh", "CN"))
        assertEquals("en", vndbLanguage("", ""))
    }
}
