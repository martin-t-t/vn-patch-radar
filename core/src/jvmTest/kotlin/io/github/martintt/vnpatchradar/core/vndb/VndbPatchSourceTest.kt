package io.github.martintt.vnpatchradar.core.vndb

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import io.github.martintt.vnpatchradar.core.Completeness
import io.github.martintt.vnpatchradar.core.EditionMatch
import io.github.martintt.vnpatchradar.core.EditionMatch.FOR_INSTALLED
import io.github.martintt.vnpatchradar.core.EditionMatch.MENTIONS_INSTALLED
import io.github.martintt.vnpatchradar.core.EditionMatch.UNKNOWN
import io.github.martintt.vnpatchradar.core.Patch
import io.github.martintt.vnpatchradar.core.PatchTarget
import io.github.martintt.vnpatchradar.core.PatchType
import io.github.martintt.vnpatchradar.core.PatchType.LANGUAGE
import io.github.martintt.vnpatchradar.core.PatchType.OTHER
import io.github.martintt.vnpatchradar.core.PatchType.RESTORATION
import io.github.martintt.vnpatchradar.core.Store
import io.github.martintt.vnpatchradar.core.TypeBasis
import io.github.martintt.vnpatchradar.core.VisualNovel
import io.github.martintt.vnpatchradar.core.db.PatchRadarDatabase
import io.github.martintt.vnpatchradar.core.identify.StoreRelease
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
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/** Uses patches recorded from VNDB on 2026-12-22. */
class VndbPatchSourceTest {
    private val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).also { PatchRadarDatabase.Schema.create(it) }
    private val database = PatchRadarDatabase(driver)
    private var now = Instant.parse("2026-12-22T12:00:00Z")
    private var online = true
    private var answer: String? = null
    private val requests = mutableListOf<String>()

    private val source =
        VndbPatchSource(
            vndb =
                VndbClient(
                    MockEngine { request ->
                        val body = request.body.toByteArray().decodeToString()
                        requests += body
                        if (!online) throw IOException("offline")
                        val id = Regex("\"v[0-9]+\"").find(body)!!.value.trim('"')
                        respond(
                            answer ?: checkNotNull(javaClass.getResource("/vndb/patches-$id.json")).readText(),
                            headers = headersOf(HttpHeaders.ContentType, "application/json"),
                        )
                    },
                ),
            database = database,
            clock =
                object : Clock {
                    override fun now() = now
                },
        )

    private val saya =
        steam("v97", "Saya no Uta", "r64727", "Saya no Uta ~ The Song of Saya - Steam Edition", "en", "zh-Hans")
    private val grisaia =
        steam("v5154", "Grisaia no Kajitsu", "r34972", "The Fruit of Grisaia - Steam Edition", "en")
    private val fate =
        steam("v11", "Fate/stay night", "r118913", "Fate/stay night REMASTERED", "en", "ja", "zh-Hans")
    private val clannad = steam("v4", "CLANNAD", "r66916", "CLANNAD - Steam Edition", "en", "zh-Hans")

    @AfterTest
    fun close() = driver.close()

    @Test
    fun matchesAndClassifiesKnownPatches() =
        runTest {
            check(saya, FOR_INSTALLED, RESTORATION, "r65464", "r65654")
            check(saya, FOR_INSTALLED, LANGUAGE, "r73047", "r79268")
            check(saya, MENTIONS_INSTALLED, OTHER, "r92521")
            check(saya, UNKNOWN, OTHER, "r481", "r3895")
            check(grisaia, FOR_INSTALLED, RESTORATION, "r45153", "r84358")
            check(grisaia, MENTIONS_INSTALLED, OTHER, "r83746")
            check(fate, FOR_INSTALLED, RESTORATION, "r167565", "r171653")
            check(fate, FOR_INSTALLED, LANGUAGE, "r131328")
            check(fate, UNKNOWN, OTHER, "r428", "r139010")
        }

    @Test
    fun nothingElseIsTakenForRestoration() =
        runTest {
            val restoration =
                listOf(saya, grisaia, fate, clannad)
                    .flatMap { patchesOf(it) }
                    .filter { it.type == RESTORATION }

            assertEquals(
                setOf("r65464", "r65654", "r45153", "r84358", "r167565", "r171653"),
                restoration.map { it.id }.toSet(),
            )
        }

    @Test
    fun leavesOutPatchesForOtherPlatforms() =
        runTest {
            val ids = patchesOf(clannad).map { it.id }

            assertEquals(29, ids.size)
            // PSP, PS Vita, Android and Switch.
            assertEquals(emptySet(), ids.intersect(setOf("r9435", "r86843", "r109579", "r122124")))
        }

    @Test
    fun labelsPatches() =
        runTest {
            val patches = patchesOf(clannad).associateBy { it.id }

            assertTrue(patches.getValue("r142279").machineTranslated)
            assertEquals(false, patches.getValue("r142112").machineTranslated)
            assertEquals(Completeness.TRIAL, patches.getValue("r5587").completeness)
            assertEquals(Completeness.PARTIAL, patches.getValue("r13119").completeness)
            assertEquals(Completeness.COMPLETE, patches.getValue("r142112").completeness)
            assertEquals("2025-09-19", patches.getValue("r142112").released)
            assertNull(patches.getValue("r161423").released)
            assertTrue(patches.values.all { it.typeBasis == TypeBasis.INFERRED })
        }

    @Test
    fun keepsTheAdultFlagWhateverTheType() =
        runTest {
            val patches = patchesOf(saya).associateBy { it.id }

            assertTrue(patches.getValue("r481").adult)
            assertTrue(patches.getValue("r73047").adult)
            assertEquals(false, patches.getValue("r65935").adult)
        }

    @Test
    fun sortsByTypeThenEditionThenNewest() =
        runTest {
            val patches = patchesOf(saya)
            val expected =
                patches.sortedWith(
                    compareBy<Patch>({ it.type }, { it.editionMatch }).thenByDescending { it.released.orEmpty() },
                )

            assertEquals(expected, patches)
            assertEquals(listOf("r131269", "r79268", "r73047"), patches.take(3).map { it.id })
        }

    @Test
    fun everyPatchLinksToVndb() =
        runTest {
            patchesOf(clannad).forEach { assertEquals("https://vndb.org/${it.id}", it.links.last().url) }
        }

    @Test
    fun labelsArchivedLinksAndCleansNotes() =
        runTest {
            answer =
                """{"more":false,"results":[{"id":"r1","title":"Patch","released":"TBA","official":false,
                "has_ero":false,"platforms":[],"languages":[],"notes":"For [url=/r64727]this[/url]",
                "vns":[{"id":"v97","rtype":"complete","olang":"ja","aliases":[],"titles":[]}],
                "extlinks":[{"label":"Site","url":"https://web.archive.org/web/2020/https://example.org"},
                {"label":"Site","url":"https://example.org/web.archive.org/"}]}]}"""

            val patch = patchesOf(saya).single()

            assertEquals(listOf(true, false, false), patch.links.map { it.archived })
            assertEquals("For this", patch.notes)
            assertEquals(FOR_INSTALLED, patch.editionMatch)
            assertEquals(false, patch.machineTranslated)
        }

    @Test
    fun unknownReleaseIsComparedWithTheOriginalLanguage() =
        runTest {
            val patches = patchesOf(saya.copy(installedReleases = emptyList())).associateBy { it.id }

            assertEquals(LANGUAGE, patches.getValue("r481").type)
            assertEquals(OTHER, patches.getValue("r139062").type)
            assertTrue(patches.values.none { it.type == RESTORATION })
            assertTrue(patches.values.all { it.typeBasis == TypeBasis.GUESSED })
        }

    @Test
    fun usesTheCacheForOneDay() =
        runTest {
            val first = patchesOf(saya)
            now += 24.hours - 1.seconds
            assertEquals(first, patchesOf(saya))
            assertEquals(1, requests.size)

            now += 1.seconds
            patchesOf(saya)
            assertEquals(2, requests.size)
        }

    @Test
    fun showsOldPatchesWhenOffline() =
        runTest {
            val first = patchesOf(saya)
            now += 48.hours
            online = false

            val result = source.findPatches(listOf(saya, fate))

            assertEquals(mapOf(saya to first), result.patches)
            assertIs<VndbException.Unreachable>(result.problem)
        }

    @Test
    fun remembersThatThereAreNoPatches() =
        runTest {
            answer = """{"results":[],"more":false}"""

            repeat(2) { assertEquals(emptyList(), patchesOf(saya)) }
            assertEquals(1, requests.size)
        }

    @Test
    fun asksForTwentyFiveVisualNovelsAtATime() =
        runTest {
            answer = """{"results":[],"more":false}"""

            source.findPatches((1..60).map { steam("v$it", "VN", "r$it", "VN - Steam Edition", "en") } + saya + saya)

            assertEquals(listOf(25, 25, 11), requests.map { it.split("[\"vn\",").size - 1 })
        }

    private suspend fun check(
        target: PatchTarget,
        edition: EditionMatch,
        type: PatchType,
        vararg ids: String,
    ) {
        val patches = patchesOf(target).associateBy { it.id }
        ids.forEach { id ->
            assertEquals(edition to type, patches.getValue(id).let { it.editionMatch to it.type }, id)
        }
    }

    private suspend fun patchesOf(target: PatchTarget): List<Patch> {
        val result = source.findPatches(listOf(target))
        assertNull(result.problem)
        return result.patches.getValue(target)
    }

    private fun steam(
        id: String,
        title: String,
        releaseId: String,
        releaseTitle: String,
        vararg languages: String,
    ): PatchTarget {
        val visualNovel = VisualNovel(id, title)
        val release = StoreRelease(releaseId, releaseTitle, languages.toSet(), adult = false, listOf(visualNovel))
        return PatchTarget(visualNovel, Store.STEAM, listOf(release))
    }
}
