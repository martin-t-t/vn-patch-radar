package io.github.martintt.vnpatchradar.desktop

import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals

class PlacesTest {
    @get:Rule
    val temporary = TemporaryFolder()

    @Test
    fun findsTheDownloadFolderOnLinux() {
        val settings = temporary.root.resolve("user-dirs.dirs")
        assertEquals(null, linuxDownloadFolder(settings.toPath(), Path.of("/home/me")))
        settings.writeText(
            "# comment\nXDG_DESKTOP_DIR=\"\$HOME/Bureau\"\nXDG_DOWNLOAD_DIR=\"\$HOME/T\u00e9l\u00e9chargements\"\n",
        )
        assertEquals(
            Path.of("/home/me/T\u00e9l\u00e9chargements"),
            linuxDownloadFolder(settings.toPath(), Path.of("/home/me")),
        )
    }
}
