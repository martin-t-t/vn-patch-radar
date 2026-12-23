package io.github.martintt.vnpatchradar.core.download

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandler
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.utils.io.ByteChannel
import io.ktor.utils.io.writeByteArray
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class DownloadClientTest {
    private val json = headersOf(HttpHeaders.ContentType, "application/json")
    private val project = DownloadSource.GitHubProject("me", "patch")
    private val requests = mutableListOf<String>()

    @Test
    fun recognisesLinks() {
        mapOf(
            "https://example.org/a/Puppet%20Pals.zip" to
                DownloadSource.DirectFile("https://example.org/a/Puppet%20Pals.zip", "Puppet Pals.zip"),
            "https://example.org/patch.7Z?key=1" to
                DownloadSource.DirectFile("https://example.org/patch.7Z?key=1", "patch.7Z"),
            "https://github.com/me/patch" to project,
            "https://github.com/me/patch/" to project,
            "https://www.github.com/me/patch.git" to project,
            "https://github.com/me/patch/releases/latest" to project,
            "https://github.com/me/patch/tree/main" to project,
            "https://github.com/me/patch/blob/main/patch.zip" to project,
            "https://github.com/me/patch/releases/tag/v1.0" to project.copy(tag = "v1.0"),
            "https://github.com/me/patch/releases/download/v1/a.zip" to
                DownloadSource.DirectFile("https://github.com/me/patch/releases/download/v1/a.zip", "a.zip"),
        ).forEach { (link, source) -> assertEquals(source, downloadSourceOf(link), link) }
        listOf(
            "http://example.org/patch.zip",
            "ftp://example.org/patch.zip",
            "https://example.org/patch.rar",
            "https://example.org/patch.zip/about",
            "https://example.org",
            "https://github.com/me",
            "https://notgithub.com/me/patch",
            "patch.zip",
            "",
        ).forEach { assertNull(downloadSourceOf(it), it) }
    }

    @Test
    fun findsTheLatestReleaseWithAllItsFiles() =
        runTest {
            val client =
                client {
                    respond(
                        """{"tag_name":"v1.2.3","assets":[
                        {"name":"a.msi","browser_download_url":"https://x/a","size":5,"digest":"sha256:AB"}]}""",
                        headers = json,
                    )
                }
            assertEquals(
                ProjectRelease("v1.2.3", listOf(DownloadableFile("a.msi", "https://x/a", 5, "ab"))),
                client.findLatestRelease("me", "patch"),
            )
            assertNull(client { respond("", HttpStatusCode.NotFound) }.findLatestRelease("me", "patch"))
        }

    @Test
    fun findsTheFilesOfARelease() =
        runTest {
            val client =
                client {
                    respond(
                        """{"tag_name":"v1","zipball_url":"https://x/zip","assets":[
                        {"name":"a.zip","browser_download_url":"https://x/a","size":5,"digest":"sha256:AB"},
                        {"name":"b.7z","browser_download_url":"https://x/b","size":6,"digest":null},
                        {"name":"a.zip.sha256","browser_download_url":"https://x/c","size":6},
                        {"name":"setup.exe","browser_download_url":"https://x/c","size":6},
                        {"name":"a-macos.zip","browser_download_url":"https://x/c","size":6},
                        {"name":"a-iOS-arm64.zip","browser_download_url":"https://x/c","size":6}]}""",
                        headers = json,
                    )
                }
            assertEquals(
                listOf(DownloadableFile("a.zip", "https://x/a", 5, "ab"), DownloadableFile("b.7z", "https://x/b", 6)),
                client.findFiles(project),
            )
            client.findFiles(project.copy(tag = "v1.0"))
            assertEquals(
                listOf("latest", "tags/v1.0").map { "https://api.github.com/repos/me/patch/releases/$it" },
                requests,
            )
        }

    @Test
    fun aReleaseWithoutFilesHasNothingToInstall() =
        runTest {
            // GitHub adds an archive of the project itself, but that is often only a description.
            val client =
                client { respond("""{"tag_name":"v1","zipball_url":"https://x/zip","assets":[]}""", headers = json) }
            assertEquals(emptyList(), client.findFiles(project))
        }

    @Test
    fun explainsAnswersOfGitHub() =
        runTest {
            assertEquals(emptyList(), client { respond("", HttpStatusCode.NotFound) }.findFiles(project))
            assertFailsWith<DownloadException.Throttled> {
                client { respond("", HttpStatusCode.Forbidden) }.findFiles(project)
            }
            assertFailsWith<DownloadException.Refused> {
                client { respond("", HttpStatusCode.BadGateway) }.findFiles(project)
            }
            assertFailsWith<DownloadException.Refused> { client { respond("[]", headers = json) }.findFiles(project) }
            assertFailsWith<DownloadException.Interrupted> { client { throw IOException("") }.findFiles(project) }
        }

    @Test
    fun downloads() =
        runTest {
            val content = ByteArray(300_000) { it.toByte() }
            val client = client { respond(content, headers = headersOf(HttpHeaders.ContentLength, "300000")) }
            var size: Long? = null
            var received = byteArrayOf()
            withContext(Dispatchers.Default) {
                client.download(FILE, { size = it }) { bytes, count -> received += bytes.copyOf(count) }
            }
            assertEquals(300_000, size)
            assertEquals(content.toList(), received.toList())
        }

    @Test
    fun followsRedirectsOnlyWhenEncrypted() =
        runTest {
            fun redirecting(target: String) =
                client { request ->
                    if (request.url.toString() == FILE.url) {
                        respond("", HttpStatusCode.Found, headersOf(HttpHeaders.Location, target))
                    } else {
                        respond("file")
                    }
                }
            redirecting("https://other.org/x").load()
            assertEquals("https://other.org/x", requests.last())
            requests.clear()
            assertFailsWith<DownloadException.Refused> { redirecting("http://other.org/x").load() }
            assertEquals(listOf(FILE.url), requests)
        }

    @Test
    fun noticesWhatIsNotTheFile() =
        runTest {
            val html = headersOf(HttpHeaders.ContentType, "text/html; charset=utf-8")
            assertFailsWith<DownloadException.Refused> { client { respond("<html>", headers = html) }.load() }
            assertFailsWith<DownloadException.Refused> { client { respond("", HttpStatusCode.NotFound) }.load() }
            assertFailsWith<DownloadException.Refused> { client { respond("") }.load() }
            assertFailsWith<DownloadException.Interrupted> { client { respond("abc") }.load(FILE.copy(size = 5)) }
            assertFailsWith<DownloadException.Interrupted> { client { throw IOException("") }.load() }
        }

    @Test
    fun givesUpOnASilentConnection() =
        runTest {
            val channel = ByteChannel(autoFlush = true)
            channel.writeByteArray(byteArrayOf(1, 2, 3))
            assertFailsWith<DownloadException.Interrupted> {
                client {
                    respond(
                        channel,
                    )
                }.download(FILE, {}) { _, _ -> }
            }
        }

    @Test
    fun problemsWithTheDiskAreNotThoseOfTheConnection() =
        runTest {
            val error =
                assertFailsWith<IOException> {
                    withContext(Dispatchers.Default) {
                        client { respond("abc") }.download(FILE, {}) { _, _ -> throw IOException("full") }
                    }
                }
            assertEquals("full", error.message)
        }

    /** In real time, because the simulated time would run out while the engine works on another thread. */
    private suspend fun DownloadClient.load(file: DownloadableFile = FILE) =
        withContext(Dispatchers.Default) { download(file, {}) { _, _ -> } }

    private fun client(answer: MockRequestHandler) =
        DownloadClient(
            MockEngine { request ->
                requests += request.url.toString()
                answer(request)
            },
        )

    private companion object {
        val FILE = DownloadableFile("a.zip", "https://example.org/a.zip")
    }
}
