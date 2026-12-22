package io.github.martintt.vnpatchradar.core.steam

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class VdfTest {
    @Test
    fun readsNestedObjects() {
        val root =
            parseVdf(
                """
                "libraryfolders"
                {
                	"0"
                	{
                		"path"		"C:\\Program Files (x86)\\Steam"
                		"apps"
                		{
                			"10"		"5"
                		}
                	}
                	"1" { "path" "D:\\Games" }
                }
                """.trimIndent(),
            )

        val folders = root.child("LibraryFolders")!!.children
        assertEquals(listOf("""C:\Program Files (x86)\Steam""", """D:\Games"""), folders.map { it.text("path") })
        assertEquals("5", folders.first().child("apps")?.text("10"))
        assertNull(folders.first().text("apps"))
        assertNull(folders.first().child("path"))
    }

    @Test
    fun readsSpecialText() {
        mapOf(
            """"k" "say \"hi\""""" to "say \"hi\"",
            """"k" "a\tb\nc"""" to "a\tb\nc",
            """"k" "a\qb"""" to """a\qb""",
            """"k" "シュタインズ・ゲート"""" to "シュタインズ・ゲート",
            """"k" """"" to "",
            """k bare""" to "bare",
            "\uFEFF// comment\n\"k\" // other\r\n \"v\" // last" to "v",
            """"K" "first" "k" "second"""" to "first",
        ).forEach { (vdf, expected) -> assertEquals(expected, parseVdf(vdf).text("k"), vdf) }
    }

    @Test
    fun emptyTextHasNoEntries() = assertEquals(VdfObject(emptyList()), parseVdf(" \n"))

    @Test
    fun reportsDamagedText() {
        listOf(
            """"a" { "b" "c"""",
            """"a" { "b" "c""",
            """"a" "b" }""",
            """"a"""",
            """{ "a" "b" }""",
            """"a" "b\""",
            "a{".repeat(100_000),
        ).forEach { assertFailsWith<VdfException>(it.take(20)) { parseVdf(it) } }
    }
}
