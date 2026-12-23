package io.github.martintt.vnpatchradar.core.download

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.UserAgent
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.get
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentLength
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.serialization.ContentConvertException
import io.ktor.serialization.kotlinx.json.json
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.io.IOException
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.time.Duration.Companion.seconds

/**
 * @property size in bytes, or null when it is not known yet.
 * @property sha256 in lower case, or null when the site does not tell.
 */
data class DownloadableFile(
    val name: String,
    val url: String,
    val size: Long? = null,
    val sha256: String? = null,
)

/** @property files everything that can be downloaded from it. */
data class ProjectRelease(
    val tag: String,
    val files: List<DownloadableFile>,
)

sealed class DownloadException(
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause) {
    /** There was no connection, or it broke off. */
    class Interrupted(
        cause: Throwable? = null,
    ) : DownloadException("The connection failed", cause)

    /** The site limits how much can be asked. */
    class Throttled : DownloadException("The site is busy")

    /** The site sent an error, or a page instead of a file. */
    class Refused(
        reason: String,
    ) : DownloadException(reason)
}

/**
 * Finds and downloads the files behind a [DownloadSource], without an account and only over HTTPS.
 *
 * @param programs whether to look for installers too.
 */
class DownloadClient(
    engine: HttpClientEngine,
    programs: Boolean = false,
) {
    private val extensions = if (programs) ARCHIVES + ".exe" else ARCHIVES

    // It never follows a redirect from HTTPS to HTTP.
    private val http =
        HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
            install(HttpTimeout) { connectTimeoutMillis = PATIENCE.inWholeMilliseconds }
            install(UserAgent) { agent = "vn-patch-radar" }
        }

    /**
     * Returns the files that can be installed, or an empty list when there are none.
     *
     * @throws DownloadException
     */
    suspend fun findFiles(source: DownloadSource): List<DownloadableFile> =
        when (source) {
            is DownloadSource.DirectFile -> listOf(DownloadableFile(source.name, source.url))
            is DownloadSource.GitHubProject -> findRelease(source)?.let(::filesOf).orEmpty()
        }

    /**
     * Returns the newest published release of a project on GitHub, or null when there is none.
     *
     * @throws DownloadException
     */
    suspend fun findLatestRelease(
        owner: String,
        project: String,
    ): ProjectRelease? =
        findRelease(DownloadSource.GitHubProject(owner, project))?.let { release ->
            ProjectRelease(release.tag, release.assets.map(::fileOf))
        }

    private suspend fun findRelease(source: DownloadSource.GitHubProject): ReleaseDto? {
        val project = "${source.owner}/${source.project}"
        val release = source.tag?.let { "tags/$it" } ?: "latest"
        val response = connecting { http.get("https://api.github.com/repos/$project/releases/$release") }
        return when {
            response.status == HttpStatusCode.NotFound -> {
                null
            }

            response.status in listOf(HttpStatusCode.Forbidden, HttpStatusCode.TooManyRequests) -> {
                throw DownloadException.Throttled()
            }

            !response.status.isSuccess() -> {
                throw DownloadException.Refused("GitHub answered with status ${response.status.value}")
            }

            else -> {
                try {
                    connecting { response.body<ReleaseDto>() }
                } catch (e: ContentConvertException) {
                    throw DownloadException.Refused("GitHub sent an answer that cannot be read: ${e.message}")
                }
            }
        }
    }

    private fun filesOf(release: ReleaseDto): List<DownloadableFile> =
        release.assets
            .filter { asset -> extensions.any { asset.name.endsWith(it, ignoreCase = true) } }
            .filterNot { OTHER_SYSTEMS.containsMatchIn(it.name) }
            .map(::fileOf)

    private fun fileOf(asset: AssetDto): DownloadableFile {
        val hash =
            asset.digest
                ?.takeIf { it.startsWith(SHA256) }
                ?.removePrefix(SHA256)
                ?.lowercase()
        return DownloadableFile(asset.name, asset.url, asset.size, hash)
    }

    /**
     * @param onStart gets the size, when the site tells it.
     * @param onBlock gets a buffer that is used again afterwards, and how many bytes of it are filled.
     * @throws DownloadException
     */
    suspend fun download(
        file: DownloadableFile,
        onStart: (Long?) -> Unit,
        onBlock: suspend (ByteArray, Int) -> Unit,
    ) = connecting {
        http.prepareGet(file.url).execute { response ->
            checkFile(response)
            val size = response.contentLength() ?: file.size
            onStart(size)
            val received = receive(response.bodyAsChannel(), onBlock)
            if (received == 0L) throw DownloadException.Refused("The file is empty")
            if (size != null && received != size) throw DownloadException.Interrupted()
        }
    }

    private fun checkFile(response: HttpResponse) {
        val status = response.status
        when {
            status == HttpStatusCode.TooManyRequests -> {
                throw DownloadException.Throttled()
            }

            !status.isSuccess() -> {
                throw DownloadException.Refused("The site answered with status ${status.value}")
            }

            response.contentType()?.match(ContentType.Text.Html) == true -> {
                throw DownloadException.Refused("The site sent a page")
            }
        }
    }

    private suspend fun receive(
        channel: ByteReadChannel,
        onBlock: suspend (ByteArray, Int) -> Unit,
    ): Long {
        val buffer = ByteArray(64 * 1024)
        var received = 0L
        while (true) {
            // Otherwise a connection that went silent would never end.
            val count =
                withTimeoutOrNull(PATIENCE) { channel.readAvailable(buffer) } ?: throw DownloadException.Interrupted()
            if (count < 0) return received
            try {
                onBlock(buffer, count)
            } catch (e: IOException) {
                throw WriteException(e)
            }
            received += count
        }
    }

    /** Hides a problem with the disk from [connecting]. */
    private class WriteException(
        val original: IOException,
    ) : Exception(original)

    private suspend fun <T> connecting(work: suspend () -> T): T =
        try {
            work()
        } catch (e: WriteException) {
            throw e.original
        } catch (e: IOException) {
            throw DownloadException.Interrupted(e)
        }

    private companion object {
        val PATIENCE = 60.seconds
        const val SHA256 = "sha256:"

        /** Windows games cannot use these. */
        val OTHER_SYSTEMS = Regex("android|macos|darwin|(^|[^a-z])ios([^a-z]|$)", RegexOption.IGNORE_CASE)
    }
}

@Serializable
private data class ReleaseDto(
    @SerialName("tag_name") val tag: String = "",
    val assets: List<AssetDto> = emptyList(),
)

@Serializable
private data class AssetDto(
    val name: String,
    @SerialName("browser_download_url") val url: String,
    val size: Long? = null,
    val digest: String? = null,
)
