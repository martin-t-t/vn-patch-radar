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
}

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
    return when {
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
