package io.github.martintt.vnpatchradar.core.match

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import io.github.martintt.vnpatchradar.core.Cover
import io.github.martintt.vnpatchradar.core.InstalledGame
import io.github.martintt.vnpatchradar.core.Store
import io.github.martintt.vnpatchradar.core.VisualNovel
import io.github.martintt.vnpatchradar.core.db.PatchRadarDatabase
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

class MatchStoreTest {
    private val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
    private val linked = ManualMatch.Linked(VisualNovel("v11", "Fate/stay night", Cover("https://a.org/1.jpg", true)))

    @AfterTest
    fun close() = driver.close()

    @Test
    fun remembersChangesAndForgets() {
        PatchRadarDatabase.Schema.create(driver)
        val database = PatchRadarDatabase(driver)
        val store = DatabaseMatchStore(database)
        val steam = InstalledGame(Store.STEAM, "10", "Ten")
        val gog = InstalledGame(Store.GOG, null, "10")

        store.save(steam, ManualMatch.NotVisualNovel)
        store.save(steam, linked)
        store.save(gog, ManualMatch.NotVisualNovel)

        val reopened = DatabaseMatchStore(database)
        assertEquals(mapOf(steam.key to linked, gog.key to ManualMatch.NotVisualNovel), reopened.load())
        assertEquals(linked, reopened.load()[steam.copy(title = "Renamed").key])

        reopened.remove(steam)
        assertEquals(setOf(gog.key), store.load().keys)
    }

    @Test
    fun ignoresWhatItCannotRead() {
        PatchRadarDatabase.Schema.create(driver)
        val database = PatchRadarDatabase(driver)
        database.gameMatchQueries.upsert("a", "from another version")

        assertEquals(emptyMap(), DatabaseMatchStore(database).load())
    }

    /** People who used the app before matches existed keep their settings. */
    @Test
    fun updatesAnOlderDatabase() {
        driver.execute(null, "CREATE TABLE settings (id INTEGER NOT NULL PRIMARY KEY, json TEXT NOT NULL)", 0)
        driver.execute(null, "INSERT INTO settings VALUES (1, 'kept')", 0)

        assertEquals(2, PatchRadarDatabase.Schema.version)
        PatchRadarDatabase.Schema.migrate(driver, 1, 2).value

        val database = PatchRadarDatabase(driver)
        DatabaseMatchStore(database).save(InstalledGame(Store.EPIC, null, "A"), linked)
        assertEquals(1, DatabaseMatchStore(database).load().size)
        assertEquals("kept", database.settingsQueries.select().executeAsOne())
    }
}
