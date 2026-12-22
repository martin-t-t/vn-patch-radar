package io.github.martintt.vnpatchradar.core.steam

/** A value in Valve's text format, used by Steam's `.vdf` and `.acf` files. */
sealed interface VdfValue

data class VdfText(
    val text: String,
) : VdfValue

/** Steam ignores the case of keys, so lookups do too. The first of several equal keys counts. */
data class VdfObject(
    val entries: List<Pair<String, VdfValue>>,
) : VdfValue {
    fun text(key: String): String? =
        entries.firstNotNullOfOrNull { (k, v) -> (v as? VdfText)?.takeIf { k.equals(key, true) } }?.text

    fun child(key: String): VdfObject? =
        entries.firstNotNullOfOrNull { (k, v) ->
            (v as? VdfObject)?.takeIf {
                k.equals(key, true)
            }
        }

    val children: List<VdfObject> get() = entries.mapNotNull { it.second as? VdfObject }
}

class VdfException(
    message: String,
) : Exception(message)

/** @throws VdfException when [text] is damaged, for example cut off. */
fun parseVdf(text: String): VdfObject = VdfParser(text.removePrefix("\uFEFF")).parse()

private class VdfParser(
    private val text: String,
) {
    private var position = 0

    fun parse() = readEntries(depth = 0)

    private fun readEntries(depth: Int): VdfObject {
        if (depth > MAX_DEPTH) fail("too many levels")
        val entries = mutableListOf<Pair<String, VdfValue>>()
        while (true) {
            skipBlanks()
            val next = text.getOrNull(position)
            if (next == null || next == '}') {
                if ((next == null) != (depth == 0)) fail("unbalanced braces")
                position++
                return VdfObject(entries)
            }
            val key = readText()
            skipBlanks()
            entries +=
                if (text.getOrNull(position) == '{') {
                    position++
                    key to readEntries(depth + 1)
                } else {
                    key to VdfText(readText())
                }
        }
    }

    private fun skipBlanks() {
        while (position < text.length) {
            when {
                text[position].isWhitespace() || text[position] == '\u0000' -> position++
                text.startsWith("//", position) -> position = text.indexOf('\n', position).orEnd()
                else -> return
            }
        }
    }

    private fun readText(): String =
        when (text.getOrNull(position)) {
            null, '{', '}' -> fail("text expected")
            '"' -> readQuoted()
            else -> readBare()
        }

    private fun readQuoted(): String =
        buildString {
            position++
            while (true) {
                when (val char = next()) {
                    '"' -> {
                        return@buildString
                    }

                    '\\' -> {
                        when (val escaped = next()) {
                            'n' -> append('\n')
                            't' -> append('\t')
                            '\\', '"' -> append(escaped)
                            else -> append(char).append(escaped)
                        }
                    }

                    else -> {
                        append(char)
                    }
                }
            }
        }

    private fun readBare(): String {
        val start = position
        while (position < text.length && !text[position].isWhitespace() && text[position] !in "{}\"") position++
        return text.substring(start, position)
    }

    private fun next(): Char = text.getOrNull(position++) ?: fail("text is cut off")

    private fun Int.orEnd() = if (this < 0) text.length else this

    private fun fail(reason: String): Nothing = throw VdfException("Damaged file: $reason at $position")

    private companion object {
        const val MAX_DEPTH = 50
    }
}
