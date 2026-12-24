package io.github.martintt.vnpatchradar.core.vndb

import io.github.martintt.vnpatchradar.core.Cover
import io.github.martintt.vnpatchradar.core.VisualNovel
import io.github.martintt.vnpatchradar.core.identify.StoreRelease
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.UserAgent
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.serialization.ContentConvertException
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.delay
import kotlinx.io.IOException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonArray
import kotlinx.serialization.json.buildJsonArray
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/** Reads the public [VNDB API](https://api.vndb.org/kana). Use one instance, so that its request limit holds. */
class VndbClient(
    engine: HttpClientEngine,
    timeSource: TimeSource = TimeSource.Monotonic,
) {
    // VNDB allows 200 requests per 5 minutes. Stay below, as other apps may share the address.
    private val limiter = RequestLimiter(maxRequests = 150, window = 5.minutes, timeSource)

    private val http =
        HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
            install(HttpTimeout) { requestTimeoutMillis = 30.seconds.inWholeMilliseconds }
            install(UserAgent) { agent = "vn-patch-radar" }
        }

    /**
     * Returns the releases sold under each of [steamIds], at most [MAX_IDS_PER_REQUEST] of them.
     * Every ID is a key of the result; its list is empty when VNDB has no match. Patches are left out.
     *
     * @throws VndbException when VNDB does not give a usable answer.
     */
    suspend fun findReleasesBySteamId(steamIds: List<String>): Map<String, List<StoreRelease>> {
        require(steamIds.size in 1..MAX_IDS_PER_REQUEST) { "Expected 1 to $MAX_IDS_PER_REQUEST IDs" }
        val filters =
            buildJsonArray {
                add("or")
                steamIds.forEach { id ->
                    addJsonArray {
                        add("extlink")
                        add("=")
                        addJsonArray {
                            add("steam")
                            add(id)
                        }
                    }
                }
            }
        val releases = queryAllReleases<ReleaseDto>(filters, RELEASE_FIELDS).filterNot { it.patch }
        return steamIds.associateWith { id ->
            releases
                .filter { release -> release.extlinks.any { it.name == "steam" && it.id == id } }
                .map { it.toStoreRelease() }
        }
    }

    /**
     * Returns the patches for each of [visualNovelIds], at most [MAX_VISUAL_NOVELS_PER_REQUEST] of them,
     * for any platform. Every ID is a key of the result.
     *
     * @throws VndbException when VNDB does not give a usable answer.
     */
    internal suspend fun findPatches(visualNovelIds: List<String>): Map<String, List<PatchDto>> {
        require(visualNovelIds.size in 1..MAX_VISUAL_NOVELS_PER_REQUEST) {
            "Expected 1 to $MAX_VISUAL_NOVELS_PER_REQUEST IDs"
        }
        val filters =
            buildJsonArray {
                add("and")
                addJsonArray {
                    add("patch")
                    add("=")
                    add(1)
                }
                addJsonArray {
                    add("or")
                    visualNovelIds.forEach { id ->
                        addJsonArray {
                            add("vn")
                            add("=")
                            addJsonArray {
                                add("id")
                                add("=")
                                add(id)
                            }
                        }
                    }
                }
            }
        val patches = queryAllReleases<PatchDto>(filters, PATCH_FIELDS)
        return visualNovelIds.associateWith { id -> patches.filter { patch -> patch.vns.any { it.id == id } } }
    }

    /**
     * Returns the visual novels whose title fits [text], best match first.
     *
     * @throws VndbException when VNDB does not give a usable answer.
     */
    suspend fun searchVisualNovels(text: String): List<VisualNovelSearchResult> {
        if (text.isBlank()) return emptyList()
        val filters =
            buildJsonArray {
                add("search")
                add("=")
                add(text.trim())
            }
        val query = QueryDto(filters, SEARCH_FIELDS, page = 1, results = MAX_SEARCH_RESULTS, sort = "searchrank")
        return read<SearchResultDto>(post("vn", query)).results.map {
            VisualNovelSearchResult(
                visualNovel = VisualNovel(it.id, it.title, it.image?.toCover()),
                originalTitle = it.originalTitle,
                year = it.released?.take(4)?.takeIf { year -> year.all(Char::isDigit) },
            )
        }
    }

    /**
     * Returns the address of one wide screenshot that everyone may see, for each of [visualNovelIds] that has one. There
     * can be at most [MAX_IDS_PER_REQUEST] of them.
     *
     * @throws VndbException when VNDB does not give a usable answer.
     */
    suspend fun findScreenshots(visualNovelIds: List<String>): Map<String, String> {
        require(visualNovelIds.size in 1..MAX_IDS_PER_REQUEST) { "Expected 1 to $MAX_IDS_PER_REQUEST IDs" }
        val filters =
            buildJsonArray {
                add("or")
                visualNovelIds.forEach { id ->
                    addJsonArray {
                        add("id")
                        add("=")
                        add(id)
                    }
                }
            }
        val answer = read<ScreenshotsDto>(post("vn", QueryDto(filters, SCREENSHOT_FIELDS, page = 1)))
        return answer.results
            .mapNotNull { novel ->
                novel.screenshots
                    .filter { it.isWide && it.sexual < SUGGESTIVE && it.violence < SUGGESTIVE }
                    .maxByOrNull { it.size.first() }
                    ?.let { novel.id to it.url }
            }.toMap()
    }

    private suspend inline fun <reified T> queryAllReleases(
        filters: JsonArray,
        fields: String,
    ): List<T> {
        val results = mutableListOf<T>()
        var page = 1
        do {
            val answer = read<T>(post("release", QueryDto(filters, fields, page = page++)))
            results += answer.results
        } while (answer.more)
        return results
    }

    private suspend fun post(
        path: String,
        query: QueryDto,
    ): HttpResponse {
        repeat(MAX_ATTEMPTS) { attempt ->
            if (attempt > 0) delay(RETRY_DELAY * attempt)
            limiter.awaitTurn()
            val response = send(path, query)
            if (response.status != HttpStatusCode.TooManyRequests) return response
        }
        throw VndbException.Throttled()
    }

    private suspend fun send(
        path: String,
        query: QueryDto,
    ): HttpResponse =
        try {
            http.post("$BASE_URL/$path") {
                contentType(ContentType.Application.Json)
                setBody(query)
            }
        } catch (e: IOException) {
            throw VndbException.Unreachable(e)
        }

    private suspend inline fun <reified T> read(response: HttpResponse): PageDto<T> {
        if (!response.status.isSuccess()) {
            throw VndbException.BadResponse("VNDB answered with status ${response.status.value}")
        }
        return try {
            response.body()
        } catch (e: ContentConvertException) {
            throw VndbException.BadResponse("VNDB sent an answer that cannot be read", e)
        } catch (e: IOException) {
            throw VndbException.Unreachable(e)
        }
    }

    private fun ReleaseDto.toStoreRelease() =
        StoreRelease(
            vndbId = id,
            title = title,
            languages = languages.mapTo(mutableSetOf()) { it.lang },
            adult = hasEro,
            visualNovels = vns.map { VisualNovel(it.id, it.title, it.image?.toCover()) },
        )

    private fun ImageDto.toCover() = Cover(url, safe = sexual < SUGGESTIVE)

    companion object {
        const val MAX_IDS_PER_REQUEST = 50
        internal const val MAX_VISUAL_NOVELS_PER_REQUEST = 25

        private const val BASE_URL = "https://api.vndb.org/kana"
        private const val RELEASE_FIELDS =
            "title,patch,has_ero,languages.lang,vns{id,title,image{url,sexual}},extlinks{name,id}"
        private const val SEARCH_FIELDS = "title,alttitle,released,image{url,sexual}"
        private const val SCREENSHOT_FIELDS = "screenshots{url,dims,sexual,violence}"
        private const val MAX_SEARCH_RESULTS = 20
        private const val PATCH_FIELDS =
            "title,released,official,has_ero,platforms,languages{lang,mtl}," +
                "vns{id,rtype,olang,aliases,titles{title,latin}},extlinks{label,url},notes"

        /** From here on, VNDB itself calls an image suggestive. */
        private const val SUGGESTIVE = 0.4
        private const val MAX_ATTEMPTS = 3
        private val RETRY_DELAY = 15.seconds
    }
}
