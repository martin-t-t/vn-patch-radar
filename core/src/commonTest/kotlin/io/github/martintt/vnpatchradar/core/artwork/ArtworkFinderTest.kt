package io.github.martintt.vnpatchradar.core.artwork

import io.github.martintt.vnpatchradar.core.vndb.VndbClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondError
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class ArtworkFinderTest {
    private val screenshot =
        """{"results":[{"id":"v2","screenshots":[
            {"url":"https://example.org/2.jpg","dims":[1280,720],"sexual":0,"violence":0}]}],"more":false}"""

    @Test
    fun prefersTheArtworkOfSteam() =
        runTest {
            val steam =
                """{"response":{"store_items":[
                    {"appid":10,"assets":{"asset_url_format":"steam/apps/10/${'$'}{FILENAME}?t=5",
                        "library_hero":"a/hero.jpg","library_hero_2x":"a/hero_2x.jpg"}},
                    {"appid":20,"assets":{"asset_url_format":"steam/apps/20/${'$'}{FILENAME}"}},
                    {"id":30,"success":15}]}}"""
            val first = ArtworkTarget("10", "v1")
            val second = ArtworkTarget("20", "v2")

            val found = finder(steam).find(listOf(first, second, ArtworkTarget(null, "v3")))

            val hero = "https://shared.akamai.steamstatic.com/store_item_assets/steam/apps/10/a/hero_2x.jpg?t=5"
            assertEquals(mapOf(first to hero, second to "https://example.org/2.jpg"), found)
        }

    @Test
    fun worksWithoutSteam() =
        runTest {
            val target = ArtworkTarget("20", "v2")

            assertEquals(mapOf(target to "https://example.org/2.jpg"), finder(null).find(listOf(target)))
        }

    private fun finder(steam: String?) =
        ArtworkFinder(
            SteamArtwork(
                MockEngine {
                    if (steam == null) respondError(HttpStatusCode.BadGateway) else respond(steam, headers = json)
                },
            ),
            VndbClient(MockEngine { respond(screenshot, headers = json) }),
        )

    private val json = headersOf(HttpHeaders.ContentType, "application/json")
}
