package io.github.martintt.vnpatchradar.patching

import com.sun.net.httpserver.HttpServer
import io.github.martintt.vnpatchradar.core.download.DownloadClient
import io.github.martintt.vnpatchradar.core.download.DownloadException
import io.github.martintt.vnpatchradar.core.download.DownloadableFile
import io.github.martintt.vnpatchradar.patcher.PatchException
import io.ktor.client.engine.java.Java
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** Uses the real network code with a server on this computer. */
class SaveDownloadTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val content = ByteArray(1_000_000) { (it % 251).toByte() }
    private val hash = "2c030d49ec131bfbbb446ad21e7a2f12cdb4f2f4f3fda3ac709dd2e68a4646c7"
    private val stopped = CountDownLatch(1)
    private val threads = Executors.newCachedThreadPool()
    private val server =
        HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0).apply {
            executor = threads
            createContext("/whole") {
                it.sendResponseHeaders(200, content.size.toLong())
                it.responseBody.use { body -> body.write(content) }
            }
            createContext("/half") {
                it.sendResponseHeaders(200, content.size.toLong())
                it.responseBody.write(content, 0, 500_000)
                it.responseBody.flush()
                stopped.await()
                it.close()
            }
            createContext("/broken") {
                it.sendResponseHeaders(200, content.size.toLong())
                it.responseBody.write(content, 0, 500_000)
                it.responseBody.flush()
                throw java.io.IOException("breaks off")
            }
            createContext("/huge") { it.sendResponseHeaders(200, Long.MAX_VALUE) }
            start()
        }

    @AfterTest
    fun stop() {
        stopped.countDown()
        server.stop(0)
        threads.shutdownNow()
    }

    @Test
    fun savesTheFileUnderAFreeName() {
        val progress = mutableListOf<Pair<Long, Long?>>()
        assertEquals("patch.zip", save("whole", sha256 = hash) { received, size -> progress += received to size })
        assertEquals("patch (1).zip", save("whole"))
        assertTrue(content.contentEquals(temporary.root.resolve("patch.zip").readBytes()))
        assertEquals(1_000_000L to 1_000_000L, progress.last())
        assertEquals(setOf("patch.zip", "patch (1).zip"), files())
    }

    @Test
    fun marksInstallersAsDownloadedOnWindows() {
        assumeTrue(System.getProperty("os.name").startsWith("Windows"))
        val file = DownloadableFile("Setup.EXE", "http://localhost:${server.address.port}/whole")
        val saved =
            runBlocking { saveDownload(DownloadClient(Java.create()), file, temporary.root.toPath()) { _, _ -> } }
        assertEquals("Setup.exe", saved.name)
        val mark = java.io.FileInputStream("$saved:Zone.Identifier").use { it.readBytes().decodeToString() }
        assertTrue("ZoneId=3" in mark)
    }

    @Test
    fun leavesNothingWhenItFails() {
        assertFailsWith<PatchException.DamagedArchive> { save("whole", sha256 = "00") }
        assertFailsWith<DownloadException.Interrupted> { save("broken") }
        assertFailsWith<DownloadException.Refused> { save("missing") }
        assertFailsWith<PatchException.NotEnoughSpace> { save("huge") }
        assertEquals(emptySet(), files())
    }

    @Test
    fun leavesNothingWhenItIsCancelled() =
        runBlocking {
            val started = CountDownLatch(1)
            val job =
                launch {
                    saveDownload(client, file("half"), temporary.root.toPath()) { _, _ -> started.countDown() }
                }
            while (started.count > 0) kotlinx.coroutines.delay(10)
            assertEquals(1, files().size)
            job.cancelAndJoin()
            assertEquals(emptySet(), files())
        }

    @Test
    fun namesAreMadeSafe() {
        mapOf(
            "Patch FR v1.0.zip" to "Patch FR v1.0.zip",
            "\u65e5\u672c.7Z" to "\u65e5\u672c.7z",
            "../../evil.zip" to "_.._evil.zip",
            "C:\\evil.zip" to "C__evil.zip",
            "nul.zip" to "patch nul.zip",
            ".zip" to "patch.zip",
            "Setup.EXE" to "Setup.exe",
            "evil.scr" to "evil.zip",
            "gpj\u202eexe.zip" to "gpj_exe.zip",
            "a".repeat(300) + ".zip" to "a".repeat(100) + ".zip",
        ).forEach { (name, safe) -> assertEquals(safe, safeFileName(name)) }
    }

    private val client = DownloadClient(Java.create())

    private fun file(
        path: String,
        sha256: String? = null,
    ) = DownloadableFile("patch.zip", "http://127.0.0.1:${server.address.port}/$path", null, sha256)

    private fun save(
        path: String,
        sha256: String? = null,
        onProgress: (Long, Long?) -> Unit = { _, _ -> },
    ) = runBlocking { saveDownload(client, file(path, sha256), temporary.root.toPath(), onProgress) }.name

    private fun files() =
        temporary.root
            .list()
            .orEmpty()
            .toSet()
}
