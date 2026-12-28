package io.github.martintt.vnpatchradar.ui

import io.github.martintt.vnpatchradar.core.DetectionProblem
import io.github.martintt.vnpatchradar.core.PatchType
import io.github.martintt.vnpatchradar.core.settings.Settings
import io.github.martintt.vnpatchradar.core.vndb.VndbException
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals

class PresentationTest {
    private val patches =
        listOf(
            patch("french"),
            patch("frenchAdult", adult = true),
            patch("frenchMachine", machineTranslated = true),
            patch("german", languages = setOf("de")),
            patch("restoration", PatchType.RESTORATION, adult = true),
            patch("fix", PatchType.OTHER),
            patch("adultFix", PatchType.OTHER, adult = true),
        )

    @Test
    fun hidesAdultExtrasButNotAdultTranslations() {
        val groups = groupPatches(patches, Settings(setOf("fr")))

        assertEquals(listOf("french", "frenchAdult", "frenchMachine"), groups.yourLanguages.map { it.id })
        assertEquals(emptyList(), groups.restoration)
        assertEquals(listOf("fix"), groups.other.map { it.id })
        assertEquals(listOf("german"), groups.otherLanguages.map { it.id })
        assertEquals(2, groups.hiddenAdult)
        assertEquals(5, groups.count)
    }

    @Test
    fun showsEverythingWhenAsked() {
        val groups = groupPatches(patches, Settings(setOf("fr"), showAdult = true))

        assertEquals(listOf("restoration"), groups.restoration.map { it.id })
        assertEquals(listOf("fix", "adultFix"), groups.other.map { it.id })
        assertEquals(0, groups.hiddenAdult)
    }

    @Test
    fun hidesMachineTranslations() {
        val groups = groupPatches(patches, Settings(setOf("fr"), showMachineTranslations = false))

        assertEquals(listOf("french", "frenchAdult"), groups.yourLanguages.map { it.id })
        assertEquals(1, groups.hiddenMachineTranslations)
    }

    @Test
    fun findsWarningsInNotes() {
        fun warningIn(notes: String) = patch("a", notes = notes).warning

        assertEquals(
            "The patch reportedly has a hidden RAT virus inside it.",
            warningIn("Works with 1.0.\nThe patch reportedly has a hidden RAT virus inside it. Made by fans."),
        )
        assertEquals("Contains MALWARE", warningIn("Contains MALWARE"))
        assertEquals(null, warningIn("Adds the pirate route. The rat is translated too."))
        assertEquals(null, warningIn("Turn off your antivirus if it does not start."))
        assertEquals(300, warningIn("virus ".repeat(100))?.length)
    }

    @Test
    fun describesCounts() {
        assertEquals("1 patch", patchCount(1))
        assertEquals("2 patches", patchCount(2))
    }

    @Test
    fun describesDates() {
        assertEquals("3 Aug 2019", readableDate("2019-08-03"))
        assertEquals("Aug 2019", readableDate("2019-08"))
        assertEquals("2019", readableDate("2019"))
        assertEquals(true, patch("a", released = "2026-12-22").isOut("2026-12-22"))
        assertEquals(false, patch("a", released = "2026-12-23").isOut("2026-12-22"))
        assertEquals(false, patch("a", released = null).isOut("2026-12-22"))
    }

    @Test
    fun explainsProblems() {
        val state = AppState(Settings(emptySet()))

        assertEquals(emptyList(), problemMessages(state))
        assertContains(
            problemMessages(state.copy(detectionProblems = listOf(DetectionProblem.LauncherNotFound))).single(),
            "Steam was not found",
        )
        assertContains(
            problemMessages(
                state.copy(detectionProblems = listOf(DetectionProblem.LibraryNotFound("D:\\Games"))),
            ).single(),
            "D:\\Games",
        )
        assertContains(problemMessages(state.copy(lookupProblem = VndbException.Throttled())).single(), "busy")
    }
}
