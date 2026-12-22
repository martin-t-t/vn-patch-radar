package io.github.martintt.vnpatchradar.core.steam

/**
 * Reads Valve's binary format, used for `shortcuts.vdf`. Numbers are returned as text.
 *
 * @throws VdfException when [bytes] is damaged, for example cut off.
 */
fun parseBinaryVdf(bytes: ByteArray): VdfObject = BinaryVdfParser(bytes).parse()

private class BinaryVdfParser(
    private val bytes: ByteArray,
) {
    private var position = 0

    fun parse() = readEntries(depth = 0)

    private fun readEntries(depth: Int): VdfObject {
        if (depth > MAX_DEPTH) fail("too many levels")
        val entries = mutableListOf<Pair<String, VdfValue>>()
        while (true) {
            val type = next().toInt()
            if (type == END) return VdfObject(entries)
            val key = readText()
            entries += key to
                when (type) {
                    OBJECT -> readEntries(depth + 1)
                    TEXT -> VdfText(readText())
                    INT -> VdfText(readNumber(Int.SIZE_BYTES).toInt().toString())
                    FLOAT -> VdfText(Float.fromBits(readNumber(Int.SIZE_BYTES).toInt()).toString())
                    UNSIGNED_LONG -> VdfText(readNumber(Long.SIZE_BYTES).toULong().toString())
                    else -> fail("unknown type $type")
                }
        }
    }

    private fun readText(): String {
        val start = position
        do {
            val byte = next()
        } while (byte != 0.toByte())
        return bytes.decodeToString(start, position - 1)
    }

    /** Little-endian. */
    private fun readNumber(size: Int): Long =
        (0 until size).fold(0L) { number, index -> number or ((next().toLong() and 0xFF) shl (8 * index)) }

    private fun next(): Byte = bytes.getOrNull(position++) ?: fail("data is cut off")

    private fun fail(reason: String): Nothing = throw VdfException("Damaged file: $reason at $position")

    private companion object {
        const val MAX_DEPTH = 50
        const val OBJECT = 0
        const val TEXT = 1
        const val INT = 2
        const val FLOAT = 3
        const val UNSIGNED_LONG = 7
        const val END = 8
    }
}
