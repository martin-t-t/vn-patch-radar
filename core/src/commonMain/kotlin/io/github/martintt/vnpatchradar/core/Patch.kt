package io.github.martintt.vnpatchradar.core

/** In the order the types are listed. */
enum class PatchType {
    LANGUAGE,
    RESTORATION,
    OTHER,
}

/** How far a [PatchType] can be trusted. */
enum class TypeBasis {
    /** The source says so. */
    STATED,

    /** Worked out by comparing the patch with the installed release. */
    INFERRED,

    /** Like [INFERRED], but the installed release is unknown, so the result is uncertain. */
    GUESSED,
}

/** Whether a patch is made for the installed edition, best match first. Read from free text, so never certain. */
enum class EditionMatch {
    FOR_INSTALLED,

    /** The installed edition is mentioned, but it is unclear how. The notes tell more. */
    MENTIONS_INSTALLED,
    UNKNOWN,
}

enum class Completeness {
    COMPLETE,
    PARTIAL,
    TRIAL,
}

/** @property archived true for a copy kept by the Wayback Machine, usually because the original page is gone. */
data class PatchLink(
    val label: String,
    val url: String,
    val archived: Boolean = false,
)

/**
 * A patch available for a visual novel.
 *
 * @property id identifier within [source], such as the VNDB release ID `r481`.
 * @property released `2019-08-13`, `2019-08` or `2019`. It can be in the future. Null when there is no date yet.
 * @property languages language codes as used by VNDB, such as `en` or `zh-Hans`.
 * @property machineTranslated true when every language of the patch is a machine translation.
 * @property adult true when the patch has adult content, whatever its [type].
 * @property platforms platform codes as used by VNDB, such as `win` or `lin`.
 * @property notes plain text.
 * @property source name of the [PatchSource] that returned the patch.
 */
data class Patch(
    val id: String,
    val title: String,
    val released: String?,
    val languages: Set<String>,
    val machineTranslated: Boolean,
    val type: PatchType,
    val typeBasis: TypeBasis,
    val editionMatch: EditionMatch,
    val completeness: Completeness,
    val official: Boolean,
    val adult: Boolean,
    val platforms: Set<String>,
    val notes: String?,
    val links: List<PatchLink>,
    val source: String,
)
