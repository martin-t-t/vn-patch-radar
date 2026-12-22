package io.github.martintt.vnpatchradar.core.vndb

// Android needs every ] escaped.
private val RAW = Regex("""\[(raw|code)\](.*?)\[/\1\]""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
private val SPOILER =
    Regex("""\[spoiler\].*?(?:\[/spoiler\]|$)""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
private val LINK =
    Regex("""\[url=([^\]\s]+)\](.*?)\[/url\]""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
private val OTHER_CODE =
    Regex("""\[/?(?:b|i|u|s|quote|spoiler|raw|code|url(?:=[^\]\s]*)?)\]""", RegexOption.IGNORE_CASE)

/**
 * Turns [VNDB formatting codes](https://vndb.org/d9#4) into plain text. Addresses of outside links
 * are kept, as some notes hold the only download link. Spoilers are left out.
 */
internal fun plainTextNotes(notes: String): String =
    buildString {
        var end = 0
        RAW.findAll(notes).forEach { raw ->
            append(removeCodes(notes.substring(end, raw.range.first)))
            append(raw.groupValues[2])
            end = raw.range.last + 1
        }
        append(removeCodes(notes.substring(end)))
    }.trim()

private fun removeCodes(text: String) =
    text
        .replace(SPOILER, "(spoiler, see VNDB)")
        .replace(LINK) { link ->
            val (url, label) = link.destructured
            if (url.startsWith("/") || url == label) label else "$label ($url)"
        }.replace(OTHER_CODE, "")
