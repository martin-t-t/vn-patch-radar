package io.github.martintt.vnpatchradar.desktop.steam

import com.sun.jna.platform.win32.WinReg
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals

class SteamFolderTest {
    @Test
    fun windowsPrefersTheUsersEntry() {
        val values = mapOf(WinReg.HKEY_CURRENT_USER to "user/steam", WinReg.HKEY_LOCAL_MACHINE to "machine/steam")

        assertEquals(
            listOf(Path.of("user/steam"), Path.of("machine/steam")),
            windowsCandidates { root, _, _ -> values[root] },
        )
    }

    @Test
    fun windowsSkipsMissingAndBlankEntries() {
        assertEquals(emptyList(), windowsCandidates { _, _, _ -> null })
        assertEquals(emptyList(), windowsCandidates { _, _, _ -> "" })
    }

    @Test
    fun linuxPrefersTheNormalInstall() {
        assertEquals(Path.of("/home/deck/.local/share/Steam"), linuxCandidates(Path.of("/home/deck")).first())
    }
}
