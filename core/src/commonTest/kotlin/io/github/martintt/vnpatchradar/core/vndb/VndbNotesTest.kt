package io.github.martintt.vnpatchradar.core.vndb

import kotlin.test.Test
import kotlin.test.assertEquals

class VndbNotesTest {
    @Test
    fun codesBecomePlainText() {
        mapOf(
            "For the [url=/r64727]Steam edition[/url]." to "For the Steam edition.",
            "[url=https://example.org/a]Download[/url]" to "Download (https://example.org/a)",
            "[url=https://example.org]https://example.org[/url]" to "https://example.org",
            "[b]Main[/b] [i]a[/i] [u]b[/u] [s]c[/s]" to "Main a b c",
            "saya cn [raw]v12[/raw].rar, [raw][b][/raw]" to "saya cn v12.rar, [b]",
            "Ending: [spoiler]everyone\nleaves[/spoiler]!" to "Ending: (spoiler, see VNDB)!",
            "[spoiler]never closed" to "(spoiler, see VNDB)",
            "Fate/stay night [Réalta Nua] [Steam]" to "Fate/stay night [Réalta Nua] [Steam]",
        ).forEach { (notes, expected) -> assertEquals(expected, plainTextNotes(notes)) }
    }
}
