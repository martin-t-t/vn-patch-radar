package io.github.martintt.vnpatchradar.patcher

import kotlin.test.Test
import kotlin.test.assertEquals

class ArchiveProgramsTest {
    private fun needed(
        vararg patch: String,
        fits: Boolean = false,
    ) = programsNeeded(patch.toList(), setOf("game.exe", "setup.exe"), fits)

    @Test
    fun findsTheProgramThatAppliesDifferences() {
        assertEquals(
            listOf("DT_patcheur-Linux", "DT_patcheur-Windows.exe"),
            needed(
                "patch/data.bin.xdelta",
                "patch/Launcher.exe.xdelta",
                "tool/xdelta3",
                "tool/xdelta3.exe",
                "DT_patcheur-Linux",
                "DT_patcheur-Windows.exe",
            ),
        )
        assertEquals(listOf("a/Apply.exe"), needed("a/Apply.exe", "a/b/helper.exe", "a/1.vcdiff", fits = true))
        // Copying them would do nothing, even if there is no program.
        assertEquals(emptyList(), needed("data.xdelta", "xdelta3.exe", "apply.bat"))
    }

    @Test
    fun findsInstallers() {
        assertEquals(listOf("French Setup.exe"), needed("French Setup.exe", "readme.txt", fits = true))
        assertEquals(listOf("x/Install.exe", "x/Setup2.exe"), needed("x/Install.exe", "x/Setup2.exe", "x/data.bin"))
    }

    @Test
    fun copiesFilesOfTheGame() {
        assertEquals(null, needed("data/script.xp3"))
        assertEquals(null, needed("game.exe", "setup.exe"))
        assertEquals(null, needed("patch.exe", "data/script.xp3"))
        assertEquals(null, needed("Config Setup.exe", "data/script.xp3", fits = true))
        assertEquals(null, needed("Uninstall.exe", "patch.xp3"))
    }
}
