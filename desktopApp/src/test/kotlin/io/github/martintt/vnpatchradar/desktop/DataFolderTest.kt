package io.github.martintt.vnpatchradar.desktop

import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals

class DataFolderTest {
    @Test
    fun followsTheSystem() {
        assertEquals(
            Path.of("local", "vn-patch-radar"),
            dataFolder(true, "home") {
                "local".takeIf { _ ->
                    it ==
                        "LOCALAPPDATA"
                }
            },
        )
        assertEquals(Path.of("home", "AppData", "Local", "vn-patch-radar"), dataFolder(true, "home") { null })
        assertEquals(
            Path.of("data", "vn-patch-radar"),
            dataFolder(false, "home") {
                "data".takeIf { _ ->
                    it ==
                        "XDG_DATA_HOME"
                }
            },
        )
        assertEquals(Path.of("home", ".local", "share", "vn-patch-radar"), dataFolder(false, "home") { "" })
    }
}
