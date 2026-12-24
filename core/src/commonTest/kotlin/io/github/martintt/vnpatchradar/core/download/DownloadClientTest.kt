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
            "https://drive.google.com/uc?export=download&id=$DRIVE_ID" to DownloadSource.GoogleDriveFile(DRIVE_ID),
            "https://drive.google.com/file/d/$DRIVE_ID/view?usp=sharing" to DownloadSource.GoogleDriveFile(DRIVE_ID),
            "https://drive.google.com/open?id=$DRIVE_ID" to DownloadSource.GoogleDriveFile(DRIVE_ID),
            "https://drive.usercontent.google.com/download?id=$DRIVE_ID" to DownloadSource.GoogleDriveFile(DRIVE_ID),
            "https://dreamtrad.fr/jeux/999/patchfr/telechargement" to DREAMTRAD,
            "https://dreamtrad.fr/jeux/999/patchfr" to DREAMTRAD,
            "https://www.dreamtrad.fr/jeux/999/patchfr/installation" to DREAMTRAD,
        ).forEach { (link, source) -> assertEquals(source, downloadSourceOf(link), link) }
        listOf(
            "http://example.org/patch.zip",
            "ftp://example.org/patch.zip",
            "https://example.org/patch.rar",
            "https://example.org/patch.zip/about",
            "https://example.org",
            "https://github.com/me",
            "https://notgithub.com/me/patch",
            "https://drive.google.com/drive/folders/$DRIVE_ID",
            "https://drive.google.com/uc?export=download&id=a&b",
            "https://dreamtrad.fr/jeux/999",
            "https://dreamtrad.fr/equipe",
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
            assertFailsWith<DownloadException.Interrupted> { client { respond("") }.load(FILE.copy(size = 5)) }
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

    @Test
    fun findsTheFileForPcOnAPageOfDreamTrad() =
        runTest {
            val client =
                client { request ->
                    when (request.url.host) {
                        "dreamtrad.fr" -> respond(DREAMTRAD_PAGE, headers = HTML)
                        DRIVE_HOST -> respond(driveWarning("DreamTrad_patch_999.zip"), headers = HTML)
                        else -> respond("", HttpStatusCode.NotFound)
                    }
                }
            val files = withContext(Dispatchers.Default) { client.findFiles(DREAMTRAD) }
            assertEquals(listOf(DownloadableFile("DreamTrad_patch_999.zip", driveUrl(DRIVE_ID))), files)
            // Not the one for the PS Vita.
            assertEquals(listOf(DREAMTRAD.url, driveUrl(DRIVE_ID)), requests)
        }

    @Test
    fun findsSmallFilesOnGoogleDrive() =
        runTest {
            val disposition = headersOf(HttpHeaders.ContentDisposition, "attachment; filename=\"patch fr.7z\"")
            val files =
                withContext(Dispatchers.Default) {
                    client { respond("7z", headers = disposition) }.findFiles(DownloadSource.GoogleDriveFile(DRIVE_ID))
                }
            assertEquals("patch fr.7z", files.single().name)
            val other = headersOf(HttpHeaders.ContentDisposition, "attachment; filename=\"notes.pdf\"")
            assertEquals(
                emptyList(),
                withContext(Dispatchers.Default) {
                    client { respond("", headers = other) }.findFiles(DownloadSource.GoogleDriveFile(DRIVE_ID))
                },
            )
        }

    @Test
    fun explainsAnswersOfGoogleDrive() =
        runTest {
            val drive = DownloadSource.GoogleDriveFile(DRIVE_ID)
            val quota = "<html><title>Google Drive - Quota exceeded</title></html>"
            assertFailsWith<DownloadException.Throttled> {
                withContext(Dispatchers.Default) { client { respond(quota, headers = HTML) }.findFiles(drive) }
            }
            assertFailsWith<DownloadException.Refused> {
                val empty = client { respond("<html></html>", headers = HTML) }
                withContext(Dispatchers.Default) { empty.findFiles(drive) }
            }
        }

    @Test
    fun confirmsTheDownloadOfALargeFileOnGoogleDrive() =
        runTest {
            val client =
                client { request ->
                    if (request.url.parameters["confirm"] == "t") {
                        respond("patch", headers = headersOf(HttpHeaders.ContentLength, "5"))
                    } else {
                        respond(driveWarning("a.zip"), headers = HTML)
                    }
                }
            var received = ""
            withContext(Dispatchers.Default) {
                client.download(DownloadableFile("a.zip", driveUrl(DRIVE_ID)), {}) { bytes, count ->
                    received += bytes.decodeToString(0, count)
                }
            }
            assertEquals("patch", received)
            assertEquals("${driveUrl(DRIVE_ID)}&confirm=t&uuid=u-1", requests.last())
        }

    @Test
    fun confirmsOnlyForGoogleDrive() =
        runTest {
            val elsewhere = driveWarning("a.zip").replace(DRIVE_HOST, "example.org")
            assertFailsWith<DownloadException.Refused> {
                client { respond(driveWarning("a.zip"), headers = HTML) }.load()
            }
            assertFailsWith<DownloadException.Refused> {
                client { respond(elsewhere, headers = HTML) }.load(DownloadableFile("a.zip", driveUrl(DRIVE_ID)))
            }
            assertEquals(0, requests.count { "example.org" in it && "download" in it })
        }

    private fun driveWarning(name: String) =
        """
        <html><head><title>Google Drive - Virus scan warning</title></head><body>
        <p class="uc-warning-subcaption">Google Drive can't scan this file for viruses.
        <span class="uc-name-size"><a href="/open?id=$DRIVE_ID">$name</a> (134M)</span> is too large.</p>
        <form id="download-form" action="https://$DRIVE_HOST/download" method="get">
        <input type="submit" id="uc-download-link" value="Download anyway"/>
        <input type="hidden" name="id" value="$DRIVE_ID"><input type="hidden" name="export" value="download">
        <input type="hidden" name="confirm" value="t"><input type="hidden" name="uuid" value="u-1"></form>
        </body></html>
        """.trimIndent()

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
        val HTML = headersOf(HttpHeaders.ContentType, "text/html; charset=utf-8")
        const val DRIVE_ID = "1-dnhG1XTwpFdyIRuBz0Sog6rFv-8eYA5"
        const val DRIVE_HOST = "drive.usercontent.google.com"
        val DREAMTRAD = DownloadSource.DreamTradPage("https://dreamtrad.fr/jeux/999/patchfr/telechargement")

        fun driveUrl(id: String) = "https://$DRIVE_HOST/download?id=$id&export=download"

        /** As the site writes its buttons. */
        val DREAMTRAD_PAGE =
            button("1HG9cuYO6NNgeNHoFeYnS4vjPWq_oxdOR", "PS Vita") +
                button(DRIVE_ID, "PC (Windows, Steam Deck, Linux)") +
                // The same links are in the data of the page, but not as buttons.
                """<script>push({"href":"https://drive.google.com/uc?id=$DRIVE_ID"})</script>"""

        fun button(
            id: String,
            platform: String,
        ) = """<a href="https://drive.google.com/uc?export=download&amp;id=$id" target="_blank" class="bg-accent">""" +
            """<svg viewBox="0 0 24 24"><path d="M12 3v12"></path></svg><span class="text-lg">$platform</span></a>"""
    }
}
