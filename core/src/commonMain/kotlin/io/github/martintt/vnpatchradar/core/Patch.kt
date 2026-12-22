package io.github.martintt.vnpatchradar.core

enum class PatchType {
    LANGUAGE,
    RESTORATION,
    OTHER,
}

data class PatchLink(
    val label: String,
    val url: String,
)

/**
 * A patch available for a visual novel.
 *
 * @property id identifier within [source], such as the VNDB release ID `r481`.
 * @property languages language codes as used by VNDB, such as `en` or `zh-Hans`.
 * @property machineTranslated true when every language of the patch is a machine translation.
 * @property typeInferred true when [type] was guessed from other fields, not stated by the source.
 * @property adult true when the patch has adult content, whatever its [type].
 * @property platforms platform codes as used by VNDB, such as `win` or `lin`.
 * @property source name of the [PatchSource] that returned the patch.
 */
data class Patch(
    val id: String,
    val title: String,
    val languages: Set<String>,
    val machineTranslated: Boolean,
    val type: PatchType,
    val typeInferred: Boolean,
    val official: Boolean,
    val adult: Boolean,
    val platforms: Set<String>,
    val notes: String?,
    val links: List<PatchLink>,
    val source: String,
)
