package io.github.martintt.vnpatchradar.core.identify

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import io.github.martintt.vnpatchradar.core.Cover
import io.github.martintt.vnpatchradar.core.InstalledGame
import io.github.martintt.vnpatchradar.core.Store
import io.github.martintt.vnpatchradar.core.VisualNovel
import io.github.martintt.vnpatchradar.core.db.PatchRadarDatabase
import io.github.martintt.vnpatchradar.core.match.DatabaseMatchStore
import io.github.martintt.vnpatchradar.core.match.ManualMatch
import io.github.martintt.vnpatchradar.core.vndb.VndbClient
import io.github.martintt.vnpatchradar.core.vndb.VndbException
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import java.io.IOException
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

class VisualNovelIdentifierTest {
    private val recorded = checkNotNull(javaClass.getResource("/vndb/releases-by-steam-id.json")).readText()
    private val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).also { PatchRadarDatabase.Schema.create(it) }
    private val database = PatchRadarDatabase(driver)
    private val matches = DatabaseMatchStore(database)
    private var now = Instant.parse("2026-12-22T12:00:00Z")
    private var online = true
    private var answer = recorded
    private val requests = mutableListOf<String>()

    private val identifier =
        VisualNovelIdentifier(
            vndb =
                VndbClient(
                    MockEngine { request ->
                        requests += request.body.toByteArray().decodeToString()
                        if (!online) throw IOException("offline")
                        respond(answer, headers = headersOf(HttpHeaders.ContentType, "application/json"))
                    },
                ),
            database = database,
            clock =
                object : Clock {
                    override fun now() = now
                },
        )

    private val saya = steam("702050")
    private val stardew = steam("413150")

    @AfterTest
    fun close() = driver.close()

    @Test
    fun separatesVisualNovelsFromOtherGames() =
        runTest {
            val result = identifier.identify(listOf(saya, stardew))

            assertNull(result.problem)
            val identified = assertIs<Identification.Identified>(result.identifications[0])
            assertEquals("Saya no Uta", identified.visualNovels.single().title)
            val release = identified.releases.single()
            assertEquals("r64727", release.vndbId)
            assertEquals(
                Cover("https://t.vndb.org/cv/68/93368.jpg", safe = false),
                identified.visualNovels.single().cover,
            )
            assertEquals("Saya no Uta ~ The Song of Saya - Steam Edition", release.title)
            assertEquals(setOf("en", "zh-Hans"), release.languages)
            assertEquals(false, release.adult)
            assertEquals(Identification.Unidentified(stardew), result.identifications[1])
        }

    @Test
    fun gamesWithoutSteamIdAreNotLookedUp() =
        runTest {
            val games =
                listOf(
                    InstalledGame(Store.GOG, "702050", "GOG game"),
                    InstalledGame(Store.OTHER, null, "Shortcut"),
                    steam("not a number"),
                )

            assertEquals(games.map { Identification.Unidentified(it) }, identifier.identify(games).identifications)
            assertEquals(0, requests.size)
        }

    @Test
    fun usesTheCacheForSevenDays() =
        runTest {
            val first = identifier.identify(listOf(saya, stardew))
            now += 7.days - 1.seconds
            assertEquals(first, identifier.identify(listOf(saya, stardew)))
            assertEquals(1, requests.size)

            now += 1.seconds
            identifier.identify(listOf(saya, stardew))
            assertEquals(2, requests.size)
        }

    @Test
    fun looksUpOnlyNewGames() =
        runTest {
            identifier.identify(listOf(saya))
            identifier.identify(listOf(saya, stardew))

            assertEquals(false, "702050" in requests.last())
            assertEquals(true, "413150" in requests.last())
        }

    @Test
    fun showsOldResultsWhenOffline() =
        runTest {
            val first = identifier.identify(listOf(saya))
            now += 30.days
            online = false

            val result = identifier.identify(listOf(saya, stardew))

            assertEquals(first.identifications.single(), result.identifications[0])
            assertEquals(Identification.NotChecked(stardew), result.identifications[1])
            assertIs<VndbException.Unreachable>(result.problem)
        }

    @Test
    fun theUserCountsMoreThanVndb() =
        runTest {
            val other = VisualNovel("v11", "Fate/stay night")
            matches.save(saya, ManualMatch.Linked(other))
            matches.save(stardew, ManualMatch.NotVisualNovel)

            assertEquals(
                listOf(Identification.Matched(saya, other, emptyList()), Identification.Hidden(stardew)),
                identifier.identify(listOf(saya, stardew)).identifications,
            )

            matches.remove(saya)
            matches.remove(stardew)
            val result = identifier.identify(listOf(saya, stardew)).identifications
            assertIs<Identification.Identified>(result[0])
            assertIs<Identification.Unidentified>(result[1])
        }

    @Test
    fun aMatchKeepsTheReleaseThatVndbKnows() =
        runTest {
            val novel = assertIs<Identification.Identified>(identifier.identify(listOf(saya)).identifications[0])
            matches.save(saya, ManualMatch.Linked(novel.visualNovels.single()))

            val matched = assertIs<Identification.Matched>(identifier.identify(listOf(saya)).identifications[0])
            assertEquals(novel.releases, matched.releases)
        }

    @Test
    fun matchesWorkOfflineAndForOtherStores() =
        runTest {
            online = false
            val gog = InstalledGame(Store.GOG, null, "Saya no Uta")
            val novel = VisualNovel("v97", "Saya no Uta")

            assertEquals(Identification.Unidentified(gog), identifier.identify(listOf(gog)).identifications.single())
            matches.save(gog, ManualMatch.Linked(novel))
            assertEquals(
                Identification.Matched(gog, novel, emptyList()),
                identifier.identify(listOf(gog)).identifications.single(),
            )
        }

    @Test
    fun offlineWithoutCacheKnowsNothing() =
        runTest {
            online = false

            val result = identifier.identify(listOf(saya))

            assertEquals(listOf(Identification.NotChecked(saya)), result.identifications)
            assertIs<VndbException.Unreachable>(result.problem)
        }

    @Test
    fun sendsIdsInBatchesOfFifty() =
        runTest {
            answer = """{"results":[],"more":false}"""

            identifier.identify((1..120).map { steam("$it") } + steam("1"))

            assertEquals(listOf(50, 50, 20), requests.map { it.split("extlink\",").size - 1 })
        }

    @Test
    fun fetchesAgainWhenTheCacheCannotBeRead() =
        runTest {
            database.storeLookupQueries.upsert("STEAM", "702050", "from another version", now.toEpochMilliseconds())

            assertIs<Identification.Identified>(identifier.identify(listOf(saya)).identifications.single())
        }

    @Test
    fun fetchesAgainWhenTheClockWentBack() =
        runTest {
            identifier.identify(listOf(saya))
            now -= 1.days
            identifier.identify(listOf(saya))

            assertEquals(2, requests.size)
        }

    private fun steam(id: String) = InstalledGame(Store.STEAM, id, "Game $id")
}
