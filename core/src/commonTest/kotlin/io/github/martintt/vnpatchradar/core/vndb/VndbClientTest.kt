package io.github.martintt.vnpatchradar.core.vndb

import io.github.martintt.vnpatchradar.core.Cover
import io.github.martintt.vnpatchradar.core.VisualNovel
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondError
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.testTimeSource
import kotlinx.io.IOException
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

@OptIn(ExperimentalCoroutinesApi::class)
class VndbClientTest {
    private val requests = mutableListOf<String>()

    @Test
    fun keepsWhatLaterStepsNeed() =
        runTest {
            val found = client { json(page(release("r1", steamId = "10"))) }.findReleasesBySteamId(listOf("10"))

            val release = found.getValue("10").single()
            assertEquals("r1", release.vndbId)
            assertEquals("Title r1", release.title)
            assertEquals(setOf("en", "ja"), release.languages)
            assertEquals(true, release.adult)
            assertEquals(listOf("v1"), release.visualNovels.map { it.vndbId })
        }

    @Test
    fun idWithoutMatchHasNoReleases() =
        runTest {
            val found = client { json(page()) }.findReleasesBySteamId(listOf("10"))

            assertEquals(mapOf("10" to emptyList()), found)
        }

    @Test
    fun leavesOutPatches() =
        runTest {
            val answer = page(release("r1", "10"), release("r2", "10", patch = true))
            val found = client { json(answer) }.findReleasesBySteamId(listOf("10"))

            assertEquals(listOf("r1"), found.getValue("10").map { it.vndbId })
        }

    @Test
    fun keepsEveryReleaseOfAnId() =
        runTest {
            val answer = page(release("r1", "10"), release("r2", "20"), release("r3", "10"))
            val found = client { json(answer) }.findReleasesBySteamId(listOf("10", "20"))

            assertEquals(listOf("r1", "r3"), found.getValue("10").map { it.vndbId })
            assertEquals(listOf("r2"), found.getValue("20").map { it.vndbId })
        }

    @Test
    fun readsEveryPage() =
        runTest {
            val found =
                client { number ->
                    json(page(release("r$number", "10"), more = number < 3))
                }.findReleasesBySteamId(listOf("10"))

            assertEquals(listOf("r1", "r2", "r3"), found.getValue("10").map { it.vndbId })
            requests.forEachIndexed { index, body -> assertContains(body, "\"page\":${index + 1}") }
        }

    @Test
    fun sendsOneFilterPerId() =
        runTest {
            client { json(page()) }.findReleasesBySteamId(listOf("10", "20"))

            assertContains(
                requests.single(),
                """["or",["extlink","=",["steam","10"]],["extlink","=",["steam","20"]]]""",
            )
            assertContains(requests.single(), "\"results\":100")
        }

    @Test
    fun retriesWhenThrottled() =
        runTest {
            val client =
                client { number ->
                    if (number < 3) respondError(HttpStatusCode.TooManyRequests) else json(page(release("r1", "10")))
                }

            assertEquals(1, client.findReleasesBySteamId(listOf("10")).getValue("10").size)
            assertEquals(45_000, currentTime)
        }

    @Test
    fun givesUpAfterThreeThrottledAttempts() =
        runTest {
            val client = client { respondError(HttpStatusCode.TooManyRequests) }

            assertFailsWith<VndbException.Throttled> { client.findReleasesBySteamId(listOf("10")) }
            assertEquals(3, requests.size)
        }

    @Test
    fun reportsOtherFailures() =
        runTest {
            assertFailsWith<VndbException.Unreachable> {
                client { throw IOException("offline") }.findReleasesBySteamId(listOf("10"))
            }
            assertFailsWith<VndbException.BadResponse> {
                client { respondError(HttpStatusCode.InternalServerError) }.findReleasesBySteamId(listOf("10"))
            }
            assertFailsWith<VndbException.BadResponse> {
                client { json("""{"unexpected":true}""") }.findReleasesBySteamId(listOf("10"))
            }
            assertFailsWith<VndbException.BadResponse> {
                client { json("not json") }.findReleasesBySteamId(listOf("10"))
            }
        }

    @Test
    fun searchesByTitle() =
        runTest {
            val answer =
                page(
                    """{"id":"v1","title":"One","alttitle":"\u4e00","released":"2004-01-30",
                        "image":{"url":"https://example.org/1.jpg","sexual":1.2}}""",
                    """{"id":"v2","title":"Two","alttitle":null,"released":"TBA","image":null}""",
                )
            val found = client { json(answer) }.searchVisualNovels(" one ")

            assertEquals(
                listOf(
                    VisualNovelSearchResult(
                        VisualNovel("v1", "One", Cover("https://example.org/1.jpg", safe = false)),
                        "\u4e00",
                        "2004",
                    ),
                    VisualNovelSearchResult(VisualNovel("v2", "Two"), null, null),
                ),
                found,
            )
            assertContains(requests.single(), """["search","=","one"]""")
            assertContains(requests.single(), """"sort":"searchrank"""")
        }

    @Test
    fun doesNotSearchForNothing() =
        runTest {
            assertEquals(emptyList(), client { json(page()) }.searchVisualNovels("  "))
            assertEquals(0, requests.size)
        }

    @Test
    fun findsAWideScreenshotForEveryone() =
        runTest {
            fun shot(
                name: String,
                size: String,
                sexual: Double = 0.0,
            ) = """{"url":"https://example.org/$name.jpg","dims":[$size],"sexual":$sexual,"violence":0}"""
            val shots =
                listOf(shot("tall", "900,1600"), shot("small", "800,600"), shot("best", "1280,720")) +
                    shot("adult", "1920,1080", sexual = 1.5)
            val answer = page("""{"id":"v1","screenshots":$shots}""", """{"id":"v2","screenshots":[]}""")

            val found = client { json(answer) }.findScreenshots(listOf("v1", "v2"))

            assertEquals(mapOf("v1" to "https://example.org/best.jpg"), found)
        }

    @Test
    fun waitsWhenTheRequestLimitIsReached() =
        runTest {
            val client = client { json(page()) }

            repeat(150) { client.findReleasesBySteamId(listOf("10")) }
            assertEquals(0, currentTime)
            client.findReleasesBySteamId(listOf("10"))
            assertEquals(300_000, currentTime)
        }

    private fun TestScope.client(answer: suspend MockRequestHandleScope.(number: Int) -> HttpResponseData): VndbClient {
        val dispatcher = StandardTestDispatcher(testScheduler)
        requests.clear()
        val engine =
            MockEngine.create {
                this.dispatcher = dispatcher
                addHandler { request: HttpRequestData ->
                    requests += request.body.toByteArray().decodeToString()
                    answer(requests.size)
                }
            }
        return VndbClient(engine, testTimeSource)
    }

    private fun MockRequestHandleScope.json(body: String) =
        respond(body, headers = headersOf(HttpHeaders.ContentType, "application/json"))

    private fun page(
        vararg releases: String,
        more: Boolean = false,
    ) = """{"results":[${releases.joinToString()}],"more":$more}"""

    private fun release(
        id: String,
        steamId: String,
        patch: Boolean = false,
    ) = """{"id":"$id","title":"Title $id","patch":$patch,"has_ero":true,
        "languages":[{"lang":"en"},{"lang":"ja"}],"vns":[{"id":"v1","title":"VN"}],
        "extlinks":[{"name":"steam","id":"$steamId"},{"name":"steamdb","id":"$steamId"}]}"""
}
