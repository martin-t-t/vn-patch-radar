package io.github.martintt.vnpatchradar.core.vndb

import io.github.martintt.vnpatchradar.core.EditionMatch
import io.github.martintt.vnpatchradar.core.PatchTarget
import io.github.martintt.vnpatchradar.core.Store

/**
 * Tells from a patch's notes and title whether it is made for the installed edition.
 *
 * Deliberately strict: a plain mention is not enough, as many patches port content from
 * one edition to another and so name both.
 */
internal class EditionMatcher(
    private val target: PatchTarget,
) {
    private val ids = target.installedReleases.joinToString("|") { it.vndbId }
    private val storeName = if (target.store == Store.STEAM) "steam" else null

    /** A store can sell several releases, as in "the Steam release (r56179)". The ID then decides. */
    private val notAnotherRelease =
        """(?!\s*\((?:\[url=/)?${if (ids.isEmpty()) "" else "(?!(?:$ids)$WORD_END)"}r[0-9])"""

    private val madeForInstalled =
        anyOf(
            ids.ifEmpty { null }?.let { """(?:\[url=)?(?:/|https?://vndb\.org/)?(?:$it)""" },
            storeName?.let { """$it\s+(?:version|edition|release)$notAnotherRelease""" },
        )?.let { Regex("""$WORD_START(?:for|to|with)\s+(?:the\s+)?(?:$LETTER+\s+)?$it$WORD_END""", IGNORE_CASE) }

    private val mentionsInstalled =
        anyOf(ids.ifEmpty { null }, storeName)?.let { Regex("$WORD_START$it$WORD_END", IGNORE_CASE) }

    fun match(patch: PatchDto): EditionMatch {
        val notes = patch.notes.orEmpty()
        return when {
            isMadeForInstalled(notes) || isTitledLikeInstalled(patch) -> EditionMatch.FOR_INSTALLED
            mentionsInstalled?.containsMatchIn("$notes\n${patch.title}") == true -> EditionMatch.MENTIONS_INSTALLED
            else -> EditionMatch.UNKNOWN
        }
    }

    private fun isMadeForInstalled(notes: String): Boolean =
        madeForInstalled?.findAll(notes).orEmpty().any { found ->
            val sentence = notes.substring(0, found.range.first).split(SENTENCE_END).last()
            !NEGATION.containsMatchIn(sentence)
        }

    /** A release titled like the visual novel itself says nothing about the edition, so it is skipped. */
    private fun isTitledLikeInstalled(patch: PatchDto): Boolean {
        val names =
            patch.vns
                .filter { it.id == target.visualNovel.vndbId }
                .flatMap { vn -> vn.aliases + vn.titles.flatMap { listOfNotNull(it.title, it.latin) } }
                .plus(target.visualNovel.title)
                .map(::normalize)
        val title = " ${normalize(patch.title)} "
        return target.installedReleases
            .map { normalize(it.title) }
            .any { it.isNotEmpty() && it !in names && " $it " in title }
    }

    private fun normalize(title: String) = title.lowercase().replace(NOT_ALPHANUMERIC, " ").trim()

    private fun anyOf(vararg patterns: String?) =
        patterns.filterNotNull().ifEmpty { null }?.joinToString("|", "(?:", ")")

    private companion object {
        // \w and \b treat accented letters differently on Android and desktop.
        const val LETTER = """[\p{L}\p{N}]"""
        const val WORD_START = "(?<!$LETTER)"
        const val WORD_END = "(?!$LETTER)"
        val IGNORE_CASE = RegexOption.IGNORE_CASE
        val NOT_ALPHANUMERIC = Regex("""[^\p{L}\p{N}]+""")
        val SENTENCE_END = Regex("""[.!?]\s|\n""")
        val NEGATION = Regex("""$WORD_START(?:not|never|cannot|incompatible|\p{L}+n['’]t)(?!\p{L})""", IGNORE_CASE)
    }
}
