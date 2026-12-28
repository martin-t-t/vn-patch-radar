package io.github.martintt.vnpatchradar.ui

import io.github.martintt.vnpatchradar.core.Patch

private val DANGER =
    Regex(
        """\b(virus(es)?|malware|malicious|trojans?|ransomware|spyware|keyloggers?|backdoors?|infected)\b""",
        RegexOption.IGNORE_CASE,
    )

/** In small letters, it is an animal. */
private val REMOTE_ACCESS = Regex("""\bRATs?\b""")

private val SENTENCE_END = Regex("""(?<=[.!?])\s+|\n+""")

private const val MAX_WARNING = 300

/**
 * What the notes say about malware, or null when they say nothing. It may also be that there is none: the user has to
 * read it, because this app cannot tell.
 */
internal val Patch.warning: String?
    get() {
        val sentences = notes.orEmpty().split(SENTENCE_END).map { it.trim() }
        val text = sentences.filter { DANGER in it || REMOTE_ACCESS in it }.joinToString(" ")
        return if (text.length > MAX_WARNING) text.take(MAX_WARNING).trimEnd() + "…" else text.ifEmpty { null }
    }
