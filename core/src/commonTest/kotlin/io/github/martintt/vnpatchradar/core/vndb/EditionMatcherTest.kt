package io.github.martintt.vnpatchradar.core.vndb

import io.github.martintt.vnpatchradar.core.EditionMatch
import io.github.martintt.vnpatchradar.core.EditionMatch.FOR_INSTALLED
import io.github.martintt.vnpatchradar.core.EditionMatch.MENTIONS_INSTALLED
import io.github.martintt.vnpatchradar.core.EditionMatch.UNKNOWN
import io.github.martintt.vnpatchradar.core.PatchTarget
import io.github.martintt.vnpatchradar.core.Store
import io.github.martintt.vnpatchradar.core.VisualNovel
import io.github.martintt.vnpatchradar.core.identify.StoreRelease
import kotlin.test.Test
import kotlin.test.assertEquals

class EditionMatcherTest {
    @Test
    fun readsNotes() {
        mapOf(
            "For the Steam version." to FOR_INSTALLED,
            "Adds it to the [url=/r10]Unrated Edition[/url]" to FOR_INSTALLED,
            "Patch for https://vndb.org/r10." to FOR_INSTALLED,
            "Compatible with the remastered r10" to FOR_INSTALLED,
            "Ported from the Steam version (r10) to the GOG version" to MENTIONS_INSTALLED,
            "Works with r9, and r10" to MENTIONS_INSTALLED,
            "Does not work with the Steam version." to MENTIONS_INSTALLED,
            "Doesn’t work with the Steam version." to MENTIONS_INSTALLED,
            "Incompatible with r10" to MENTIONS_INSTALLED,
            "Not finished. Made for the Steam version." to FOR_INSTALLED,
            "For the Steam release (r10)" to FOR_INSTALLED,
            "For the Steam release (r56179)" to MENTIONS_INSTALLED,
            "For the Steam release (r101)" to MENTIONS_INSTALLED,
            "For r101" to UNKNOWN,
            "Works with steamed buns" to UNKNOWN,
            "" to UNKNOWN,
        ).forEach { (notes, expected) -> assertEquals(expected, match(notes = notes), notes) }
    }

    @Test
    fun readsTitles() {
        assertEquals(FOR_INSTALLED, match(title = "Story (HD edition) French patch"))
        assertEquals(UNKNOWN, match(title = "Story"))
        assertEquals(UNKNOWN, match(title = "Story - HD Editions"))
    }

    @Test
    fun releaseNamedLikeTheVisualNovelSaysNothing() {
        assertEquals(UNKNOWN, match(title = "Story", releaseTitle = "Story"))
        assertEquals(UNKNOWN, match(title = "The Tale", releaseTitle = "The Tale"))
        assertEquals(UNKNOWN, match(title = "Monogatari", releaseTitle = "Monogatari"))
    }

    @Test
    fun steamIsOnlyLookedForInSteamInstalls() {
        assertEquals(UNKNOWN, match(notes = "For the Steam version.", store = Store.GOG))
        assertEquals(FOR_INSTALLED, match(notes = "For r10.", store = Store.GOG))
    }

    @Test
    fun worksWithoutKnownRelease() {
        assertEquals(FOR_INSTALLED, match(notes = "For the Steam version.", releaseTitle = null))
        assertEquals(UNKNOWN, match(notes = "For r10.", releaseTitle = null))
        assertEquals(UNKNOWN, match(notes = "For r10.", releaseTitle = null, store = Store.OTHER))
    }

    private fun match(
        notes: String? = null,
        title: String = "Patch",
        releaseTitle: String? = "Story - HD Edition",
        store: Store = Store.STEAM,
    ): EditionMatch {
        val visualNovel = VisualNovel("v1", "Story")
        val releases =
            listOfNotNull(releaseTitle?.let { StoreRelease("r10", it, setOf("en"), false, listOf(visualNovel)) })
        val names =
            PatchedVisualNovelDto("v1", "complete", "ja", listOf("The Tale"), listOf(TitleDto("物語", "Monogatari")))
        val patch =
            PatchDto("r2", title, null, false, false, emptyList(), emptyList(), listOf(names), emptyList(), notes)
        return EditionMatcher(PatchTarget(visualNovel, store, releases)).match(patch)
    }
}
