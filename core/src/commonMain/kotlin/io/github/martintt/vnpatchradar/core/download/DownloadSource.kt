package io.github.martintt.vnpatchradar.core.download

import io.ktor.http.URLParserException
import io.ktor.http.URLProtocol
import io.ktor.http.Url

/** Something behind a link that can be downloaded without a browser. */
sealed interface DownloadSource {
    /** The link leads to the file itself. */
    data class DirectFile(
        val url: String,
        val name: String,
    ) : DownloadSource

    /** @property tag the release that the link names, or null for the latest. */
    data class GitHubProject(
        val owner: String,
        val project: String,
        val tag: String? = null,
    ) : DownloadSource

    /** A file that is shared on Google Drive with everybody who has the link. */
    data class GoogleDriveFile(
        val id: String,
    ) : DownloadSource

    /**
     * The download page of a French patch by DreamTrad. Its buttons lead to Google Drive.
     *
     * @property url of the page with the buttons.
     */
    data class DreamTradPage(
        val url: String,
    ) : DownloadSource
}

/** IDs of Google Drive have letters, digits, `-` and `_`. */
private val DRIVE_ID = Regex("[A-Za-z0-9_-]{10,}")

/** The files that can be installed. */
internal val ARCHIVES = listOf(".zip", ".7z")

/** Returns null for links that need the browser. That includes everything that is not encrypted. */
fun downloadSourceOf(link: String): DownloadSource? {
    val url =
        try {
            Url(link)
        } catch (_: URLParserException) {
            return null
        }
    // Without a protocol, it would be read as something else.
    if (url.protocol != URLProtocol.HTTPS || !link.startsWith("https://", ignoreCase = true)) return null
    val path = url.rawSegments.filter { it.isNotEmpty() }
    val name = url.segments.lastOrNull { it.isNotEmpty() }.orEmpty()
    val host = url.host.lowercase().removePrefix("www.")
    return when {
        host == "drive.google.com" || host == "drive.usercontent.google.com" -> {
            // Files are /uc?id=…, /open?id=…, /download?id=… or /file/d/…/view. Folders are not.
            val id = if (path.firstOrNull() == "file" && path.getOrNull(1) == "d") path.getOrNull(2) else null
            (id ?: url.parameters["id"]?.takeIf { path.size == 1 })
                ?.takeIf { DRIVE_ID.matches(it) }
                ?.let(DownloadSource::GoogleDriveFile)
        }

        host == "dreamtrad.fr" -> {
            if (path.size < 3 || path[0] != "jeux" || path[2] != "patchfr") return null
            DownloadSource.DreamTradPage("https://dreamtrad.fr/jeux/${path[1]}/patchfr/telechargement")
        }

        // Pages about a file in a project have its name too, but are not the file.
        url.host.removePrefix("www.") == "github.com" && path.getOrNull(2) !in listOf("raw", "archive") &&
            path.getOrNull(3) != "download" -> {
            if (path.size < 2) return null
            val isTag = path.getOrNull(2) == "releases" && path.getOrNull(3) == "tag"
            DownloadSource.GitHubProject(path[0], path[1].removeSuffix(".git"), path.getOrNull(4)?.takeIf { isTag })
        }

        ARCHIVES.any { name.endsWith(it, ignoreCase = true) } -> {
            DownloadSource.DirectFile(link, name)
        }

        else -> {
            null
        }
    }
}
