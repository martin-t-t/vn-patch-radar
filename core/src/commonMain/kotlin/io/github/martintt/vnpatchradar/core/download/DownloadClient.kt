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
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.URLBuilder
import io.ktor.http.URLProtocol
import io.ktor.http.Url
import io.ktor.http.contentLength
import io.ktor.http.contentType
import io.ktor.http.decodeURLPart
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
            is DownloadSource.GoogleDriveFile -> listOf(findDriveFile(source.id)).filter(::canInstall)
            is DownloadSource.DreamTradPage -> findDreamTradFiles(source.url)
        }

    private fun canInstall(file: DownloadableFile) = extensions.any { file.name.endsWith(it, ignoreCase = true) }

    /** Only the buttons for PC: the others are for consoles. */
    private suspend fun findDreamTradFiles(page: String): List<DownloadableFile> {
        val html = readPage(page)
        return DREAMTRAD_BUTTON
            .findAll(html)
            .filter { button -> FOR_PC.containsMatchIn(textOf(button.groupValues[2])) }
            .mapNotNull { downloadSourceOf(decodeHtml(it.groupValues[1])) as? DownloadSource.GoogleDriveFile }
            .distinct()
            .toList()
            .map { findDriveFile(it.id) }
            .filter(::canInstall)
    }

    private suspend fun readPage(url: String): String {
        val response = connecting { http.get(url) }
        val status = response.status
        if (status == HttpStatusCode.TooManyRequests) throw DownloadException.Throttled()
        if (!status.isSuccess()) throw DownloadException.Refused("The site answered with status ${status.value}")
        return connecting { response.bodyAsText() }
    }

    /**
     * Google Drive sends the file, or a page about it: for a large file, that it cannot check it for viruses, with a
     * button to download it anyway. That page names the file too.
     */
    private suspend fun findDriveFile(id: String): DownloadableFile {
        val url = driveUrl(id)
        return connecting {
            http.prepareGet(url).execute { response ->
                if (response.contentType()?.match(ContentType.Text.Html) != true) {
                    checkFile(response)
                    val name = response.headers[HttpHeaders.ContentDisposition]?.let(::fileNameOf)
                    DownloadableFile(name ?: id, url, response.contentLength())
                } else {
                    val html = response.bodyAsText()
                    val name =
                        DRIVE_NAME
                            .find(html)
                            ?.groupValues
                            ?.get(1)
                            ?.let(::decodeHtml)
                    when {
                        name != null -> DownloadableFile(name, url)
                        "quota" in html.lowercase() -> throw DownloadException.Throttled()
                        else -> throw DownloadException.Refused(NO_DRIVE_FILE)
                    }
                }
            }
        }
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
        // Google Drive may first ask to confirm a large file, once.
        val confirmed =
            http.prepareGet(file.url).execute { response ->
                if (isFromDrive(response)) {
                    confirmedDriveUrl(response.bodyAsText()) ?: throw DownloadException.Refused(NO_DRIVE_FILE)
                } else {
                    receiveFile(response, file, onStart, onBlock)
                    null
                }
            }
        if (confirmed != null) {
            http.prepareGet(confirmed).execute { receiveFile(it, file, onStart, onBlock) }
        }
    }

    private suspend fun receiveFile(
        response: HttpResponse,
        file: DownloadableFile,
        onStart: (Long?) -> Unit,
        onBlock: suspend (ByteArray, Int) -> Unit,
    ) {
        checkFile(response)
        val size = response.contentLength() ?: file.size
        onStart(size)
        val received = receive(response.bodyAsChannel(), onBlock)
        // This comes first, as a connection can break before anything arrives.
        if (size != null && received != size) throw DownloadException.Interrupted()
        if (received == 0L) throw DownloadException.Refused("The file is empty")
    }

    private fun isFromDrive(response: HttpResponse) =
        response.call.request.url.host == DRIVE_HOST &&
            response.status.isSuccess() &&
            response.contentType()?.match(ContentType.Text.Html) == true

    /** The link of the button to download anyway. It only goes back to Google Drive. */
    private fun confirmedDriveUrl(html: String): String? {
        val form = DRIVE_FORM.find(html) ?: return null
        val action = Url(decodeHtml(form.groupValues[1]))
        if (action.protocol != URLProtocol.HTTPS || action.host != DRIVE_HOST) return null
        return URLBuilder(action)
            .apply {
                HIDDEN_INPUT.findAll(form.groupValues[2]).forEach {
                    parameters.append(it.groupValues[1], decodeHtml(it.groupValues[2]))
                }
            }.buildString()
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

        const val DRIVE_HOST = "drive.usercontent.google.com"
        const val NO_DRIVE_FILE = "Google Drive did not give the file"

        fun driveUrl(id: String) = "https://$DRIVE_HOST/download?id=$id&export=download"

        /** In the page that asks to confirm, as `<span class="uc-name-size"><a href="…">name</a> (134M)</span>`. */
        val DRIVE_NAME = Regex("""class="uc-name-size"><a [^>]*>([^<]+)</a>""")
        val DRIVE_FORM = Regex("""<form [^>]*id="download-form"[^>]*action="([^"]+)"[^>]*>([\s\S]*?)</form>""")
        val HIDDEN_INPUT = Regex("""<input type="hidden" name="([A-Za-z_]+)" value="([^"]*)">""")

        /** A button of DreamTrad: a link to Google Drive, with the platform as its text. */
        val DREAMTRAD_BUTTON = Regex("""<a href="(https://drive\.google\.com/[^"]+)"[^>]*>([\s\S]*?)</a>""")

        /** "PC (Windows, Steam Deck, Linux)", and not "PS Vita" or "Xbox, Gamepass, Microsoft Store". */
        val FOR_PC = Regex("""\bPC\b|Windows|Steam""", RegexOption.IGNORE_CASE)

        private val TAG = Regex("<[^>]*>")
        private val FILE_NAME = Regex("""filename\*?=(?:UTF-8'')?"?([^";]+)"?""", RegexOption.IGNORE_CASE)

        fun textOf(html: String) = decodeHtml(TAG.replace(html, " ")).trim()

        fun fileNameOf(disposition: String): String? {
            val name = FILE_NAME.find(disposition)?.groupValues?.get(1) ?: return null
            // A name with a % that is not an escape stays as it is.
            return runCatching { name.decodeURLPart() }.getOrDefault(name).substringAfterLast('/')
        }

        fun decodeHtml(text: String) =
            text
                .replace("&quot;", "\"")
                .replace("&#39;", "'")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&amp;", "&")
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
