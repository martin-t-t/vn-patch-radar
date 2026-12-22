package io.github.martintt.vnpatchradar.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class VisualNovelTest {
    @Test
    fun acceptsVisualNovelIds() {
        assertEquals("v97", VisualNovel("v97", "Saya no Uta").vndbId)
    }

    @Test
    fun rejectsOtherIds() {
        listOf("97", "r481", "v", "v0", "v97 ").forEach { id ->
            assertFailsWith<IllegalArgumentException>(id) { VisualNovel(id, "Saya no Uta") }
        }
    }
}
