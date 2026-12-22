package io.github.martintt.vnpatchradar.core

import io.github.martintt.vnpatchradar.core.steam.VdfException
import io.github.martintt.vnpatchradar.core.steam.parseBinaryVdf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class BinaryVdfTest {
    private val sample =
        text("\u0000list\u0000\u0001Name\u0000Rêve 夢\u0000") +
            text("\u0002id\u0000") + byteArrayOf(-2, -1, -1, -1) +
            text("\u0003scale\u0000") + byteArrayOf(0, 0, 0xC0.toByte(), 0x3F) +
            text("\u0007big\u0000") + ByteArray(8) { -1 } +
            text("\u0000tags\u0000\b\b\b")

    @Test
    fun readsEveryType() {
        val list = parseBinaryVdf(sample).child("list")

        assertEquals("Rêve 夢", list?.text("name"))
        assertEquals("-2", list?.text("id"))
        assertEquals("1.5", list?.text("scale"))
        assertEquals("18446744073709551615", list?.text("big"))
        assertEquals(emptyList(), list?.child("tags")?.entries)
    }

    @Test
    fun rejectsDamagedData() {
        for (size in 0 until sample.size) {
            assertFailsWith<VdfException>("cut at $size") { parseBinaryVdf(sample.copyOf(size)) }
        }
        assertFailsWith<VdfException> { parseBinaryVdf(text("\u0063key\u0000\b")) }
        assertFailsWith<VdfException> { parseBinaryVdf(text("\u0000a\u0000".repeat(10_000))) }
    }

    private fun text(text: String) = text.encodeToByteArray()
}
