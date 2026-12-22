package io.github.martintt.vnpatchradar.core.vndb

import io.github.martintt.vnpatchradar.core.EditionMatch
import io.github.martintt.vnpatchradar.core.PatchTarget
import io.github.martintt.vnpatchradar.core.PatchType

/** Guesses what a patch is for, since VNDB does not say. */
internal fun classify(
    patch: PatchDto,
    target: PatchTarget,
    editionMatch: EditionMatch,
): PatchType {
    val installed = target.installedReleases
    val installedLanguages =
        if (installed.isEmpty()) {
            patch.vns.filter { it.id == target.visualNovel.vndbId }.map { it.originalLanguage }
        } else {
            installed.flatMap { it.languages }
        }
    return when {
        patch.languages.any { it.lang !in installedLanguages } -> PatchType.LANGUAGE

        // Without the edition, old full translations would be listed as restoration patches.
        patch.hasEro &&
            installed.isNotEmpty() &&
            installed.none { it.adult } &&
            editionMatch == EditionMatch.FOR_INSTALLED -> PatchType.RESTORATION

        else -> PatchType.OTHER
    }
}
