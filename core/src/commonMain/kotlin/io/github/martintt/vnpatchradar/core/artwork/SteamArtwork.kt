package io.github.martintt.vnpatchradar.core.artwork

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.UserAgent
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import kotlin.time.Duration.Companion.seconds

/** Asks the Steam store for the wide pictures that its library shows. */
class SteamArtwork(
    engine: HttpClientEngine,
) {
    private val http =
        HttpClient(engine) {
            expectSuccess = true
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
            install(HttpTimeout) { requestTimeoutMillis = 20.seconds.inWholeMilliseconds }
            install(UserAgent) { agent = "vn-patch-radar" }
        }

    /** Returns the address of the picture for each of [steamIds] that has one. */
    suspend fun findHeroes(steamIds: List<String>): Map<String, String> {
        val query =
            buildJsonObject {
                putJsonArray("ids") {
                    steamIds.mapNotNull { it.toLongOrNull() }.forEach { addJsonObject { put("appid", it) } }
                }
                putJsonObject("context") {
                    put("language", "english")
                    put("country_code", "US")
                }
                putJsonObject("data_request") { put("include_assets", true) }
            }
        val answer = http.get(ITEMS_URL) { parameter("input_json", query.toString()) }.body<AnswerDto>()
        return answer.response.items
            .mapNotNull { item -> item.assets?.heroUrl()?.let { "${item.appId}" to it } }
            .toMap()
    }

    private fun AssetsDto.heroUrl(): String? {
        val file = largeHero ?: hero ?: return null
        return format?.let { PICTURES_URL + it.replace("\${FILENAME}", file) }
    }

    @Serializable
    private data class AnswerDto(
        val response: ItemsDto,
    )

    @Serializable
    private data class ItemsDto(
        @SerialName("store_items") val items: List<ItemDto> = emptyList(),
    )

    @Serializable
    private data class ItemDto(
        @SerialName("appid") val appId: Long = 0,
        val assets: AssetsDto? = null,
    )

    @Serializable
    private data class AssetsDto(
        @SerialName("asset_url_format") val format: String? = null,
        @SerialName("library_hero") val hero: String? = null,
        @SerialName("library_hero_2x") val largeHero: String? = null,
    )

    companion object {
        const val MAX_IDS_PER_REQUEST = 50
        private const val ITEMS_URL = "https://api.steampowered.com/IStoreBrowseService/GetItems/v1/"
        private const val PICTURES_URL = "https://shared.akamai.steamstatic.com/store_item_assets/"
    }
}
