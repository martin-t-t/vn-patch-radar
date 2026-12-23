package io.github.martintt.vnpatchradar.desktop

import io.github.martintt.vnpatchradar.core.download.DownloadClient
import io.github.martintt.vnpatchradar.patching.Installation
import io.github.martintt.vnpatchradar.patching.ReleaseUpdater
import io.github.martintt.vnpatchradar.patching.isNewer
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.headersOf
import kotlinx.coroutines.runBlocking
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.isExecutable
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UpdatesTest {
    private val folder = Files.createTempDirectory("updates")
    private val content = "new version"
    private var hash: String? = sha256(content)
    private var tag = "v0.10.0"
    private var url = "https://github.com/martin-t-t/vn-patch-radar/releases/download/v0.10.0/app-test.bin"
    private var closed = 0

    private val installation =
        object : Installation {
            override val suffix = "-test.bin"
            override val download: Path = folder.resolve("updates/update.bin")
            var prepared = 0
            var restarts = 0

            override fun prepare() {
                prepared++
            }

            override suspend fun restartWhenClosed() {
                restarts++
            }
        }

    @AfterTest
    fun cleanUp() {
        folder.toFile().deleteRecursively()
    }

    @Test
    fun comparesVersionsAsNumbers() {
        assertTrue(isNewer("0.10.0", "0.9.9"))
        assertTrue(isNewer("1.0.0", "0.99.99"))
        listOf("0.2.0", "0.1.9", "0.3", "0.3.0-beta", "", "x.y.z").forEach { assertFalse(isNewer(it, "0.2.0"), it) }
        assertFalse(isNewer("0.3.0", "unknown"))
    }

    @Test
    fun downloadsANewerVersion() =
        runBlocking {
            val updater = updater("0.2.0")
            assertEquals("0.10.0", updater.findNewer())
            val progress = mutableListOf<Float>()
            updater.download { progress += it }
            assertEquals(content, installation.download.readText())
            assertEquals(1f, progress.last())
            assertEquals(1, installation.prepared)
            assertEquals(0, installation.restarts)
            updater.restart()
            assertEquals(1, installation.restarts)
            assertEquals(1, closed)
        }

    @Test
    fun offersOnlyWhatIsNewerAndCanBeChecked() =
        runBlocking {
            assertNull(updater("0.10.0").findNewer())
            hash = null
            assertNull(updater("0.2.0").findNewer())
            hash = sha256(content)
            url = "https://github.com/someone/else/releases/download/v0.10.0/app-test.bin"
            assertNull(updater("0.2.0").findNewer())
        }

    @Test
    fun refusesAnotherFile() {
        runBlocking {
            hash = sha256("something else")
            val updater = updater("0.2.0")
            updater.findNewer()
            assertFailsWith<IOException> { updater.download {} }
            assertEquals(0, installation.prepared)
            assertFalse(installation.download.exists())
        }
    }

    @Test
    fun removesTheInstallerOfTheLastUpdate() =
        runBlocking {
            installation.download.parent.createDirectories()
            installation.download.writeText("old")
            updater("0.10.0").findNewer()
            assertFalse(installation.download.exists())
        }

    @Test
    fun knowsHowItIsInstalled() {
        val properties = mapOf("jpackage.app-path" to "C:\\Apps\\VN Patch Radar.exe")
        val environment = mapOf("APPIMAGE" to "/home/deck/radar.AppImage")
        assertTrue(installation(folder, true, properties::get, environment::get) is WindowsInstallation)
        assertTrue(installation(folder, false, properties::get, environment::get) is AppImage)
        assertNull(installation(folder, true, { null }, environment::get))
        assertNull(installation(folder, false, properties::get) { null })
    }

    @Test
    fun replacesTheAppImageUnderItsName() {
        if (IS_WINDOWS) return
        val file = folder.resolve("My radar.AppImage")
        file.writeText("old")
        val image = AppImage(file)
        image.download.writeText("new")
        image.prepare()
        assertEquals("new", file.readText())
        assertTrue(file.isExecutable())
        assertEquals(listOf(file), folder.listDirectoryEntries())
    }

    @Test
    fun theScriptCanBeAnArgument() {
        assertFalse('"' in checkNotNull(javaClass.getResource("/update.ps1")).readText())
    }

    private fun updater(version: String) =
        ReleaseUpdater(
            version,
            installation,
            DownloadClient(
                MockEngine { request ->
                    if (request.url.host == "api.github.com") {
                        val digest = hash?.let { "\"sha256:$it\"" }
                        respond(
                            """{"tag_name":"$tag","assets":[{"name":"app-test.bin","browser_download_url":"$url",
                            "size":${content.length},"digest":$digest}]}""",
                            headers = headersOf(HttpHeaders.ContentType, "application/json"),
                        )
                    } else {
                        respond(content)
                    }
                },
            ),
        ) { closed++ }

    private fun sha256(text: String) =
        MessageDigest.getInstance("SHA-256").digest(text.encodeToByteArray()).joinToString("") { "%02x".format(it) }
}
