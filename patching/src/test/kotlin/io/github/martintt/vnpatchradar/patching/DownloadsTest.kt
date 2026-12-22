package io.github.martintt.vnpatchradar.patching

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assume.assumeFalse
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

class DownloadsTest {
    @get:Rule
    val temporary = TemporaryFolder()

    @Test
    fun findsOnlyNewArchives() =
        watch(before = { file("old.zip", "old") }) { found ->
            file("photo.jpg", "new")
            file("French.ZIP", "new")
            assertEquals("French.ZIP", found.next())
            file("fix.7z", "new")
            assertEquals("fix.7z", found.next())
            found.expectNothing()
        }

    @Test
    fun findsAFileThatWasReplaced() =
        watch(before = { file("patch.zip", "old") }) { found ->
            file("patch.zip", "newer")
            assertEquals("patch.zip", found.next())
        }

    @Test
    fun waitsForFirefox() =
        watch { found ->
            file("patch.zip", "")
            val part = file("aBcD.zip.part", "half")
            found.expectNothing()
            part.appendText(" and half")
            file("patch.zip", "").delete()
            part.renameTo(File(temporary.root, "patch.zip"))
            assertEquals("patch.zip", found.next())
        }

    @Test
    fun waitsForChromeAndOthers() =
        watch { found ->
            val part = file("Unconfirmed 12.crdownload", "half")
            file("other.zip", "half")
            val marker = file("other.zip.part", "x")
            found.expectNothing()
            part.renameTo(File(temporary.root, "patch.zip"))
            assertEquals("patch.zip", found.next())
            marker.delete()
            assertEquals("other.zip", found.next())
        }

    /** The name that Android's own download manager uses until the file is complete. */
    @Test
    fun waitsForAndroid() {
        // Windows does not hide files by name.
        assumeFalse(System.getProperty("os.name").startsWith("Windows"))
        watch { found ->
            val part = file(".pending-1767000000-patch.zip", "half")
            found.expectNothing()
            part.renameTo(File(temporary.root, "patch.zip"))
            assertEquals("patch.zip", found.next())
        }
    }

    @Test
    fun waitsWhileAFileGrows() =
        watch { found ->
            val file = file("patch.zip", "x")
            repeat(15) {
                file.appendText("x")
                delay(20.milliseconds)
                assertNull(found.tryReceive().getOrNull())
            }
            assertEquals("patch.zip", found.next())
            found.expectNothing()
        }

    @Test
    fun survivesAMissingFolder() =
        watch(folder = File(temporary.root, "later")) { found ->
            found.expectNothing()
            File(temporary.root, "later").mkdir()
            file("later/patch.zip", "new")
            assertEquals("patch.zip", found.next())
        }

    private fun watch(
        folder: File = temporary.root,
        before: () -> Unit = {},
        test: suspend (Channel<String>) -> Unit,
    ) = runBlocking {
        before()
        val found = Channel<String>(Channel.UNLIMITED)
        val started = CompletableDeferred<Unit>()
        val watching =
            launch {
                newDownloads({ folder.toPath() }, setOf("zip", "7z"), { it.name }, PAUSE) { started.complete(Unit) }
                    .collect(found::send)
            }
        started.await()
        test(found)
        watching.cancel()
    }

    private fun file(
        name: String,
        text: String,
    ) = File(temporary.root, name).apply { writeText(text) }

    private suspend fun Channel<String>.next() = withTimeout(10.seconds) { receive() }

    private suspend fun Channel<String>.expectNothing() {
        delay(PAUSE * 4)
        assertNull(tryReceive().getOrNull())
    }

    private companion object {
        val PAUSE = 100.milliseconds
    }
}
