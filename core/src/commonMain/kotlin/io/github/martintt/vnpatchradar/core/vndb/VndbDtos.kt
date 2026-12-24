package io.github.martintt.vnpatchradar.core.vndb

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray

@Serializable
internal data class QueryDto(
    val filters: JsonArray,
    val fields: String,
    val page: Int,
    @EncodeDefault val results: Int = 100,
    val sort: String? = null,
)

@Serializable
internal data class PageDto<T>(
    val results: List<T>,
    val more: Boolean,
)

@Serializable
internal data class ReleaseDto(
    val id: String,
    val title: String,
    val patch: Boolean,
    @SerialName("has_ero") val hasEro: Boolean,
    val languages: List<LanguageDto>,
    val vns: List<VisualNovelDto>,
    val extlinks: List<ExtlinkDto>,
)

@Serializable
internal data class LanguageDto(
    val lang: String,
)

@Serializable
internal data class VisualNovelDto(
    val id: String,
    val title: String,
    val image: ImageDto? = null,
)

@Serializable
internal data class SearchResultDto(
    val id: String,
    val title: String,
    @SerialName("alttitle") val originalTitle: String?,
    val released: String?,
    val image: ImageDto?,
)

/** @property sexual average of the votes, from 0 (safe) to 2 (explicit). */
@Serializable
internal data class ImageDto(
    val url: String,
    val sexual: Double,
)

@Serializable
internal data class ScreenshotsDto(
    val id: String,
    val screenshots: List<ScreenshotDto>,
)

/**
 * @property size width and height.
 * @property sexual and [violence] are averages of the votes, from 0 to 2.
 */
@Serializable
internal data class ScreenshotDto(
    val url: String,
    @SerialName("dims") val size: List<Int>,
    val sexual: Double,
    val violence: Double,
) {
    val isWide get() = size.size == 2 && size[0] > size[1]
}

@Serializable
internal data class ExtlinkDto(
    val name: String,
    val id: String,
)

/** A release that is a patch. Also the format of the patch cache. */
@Serializable
internal data class PatchDto(
    val id: String,
    val title: String,
    val released: String?,
    val official: Boolean,
    @SerialName("has_ero") val hasEro: Boolean,
    val platforms: List<String>,
    val languages: List<PatchLanguageDto>,
    val vns: List<PatchedVisualNovelDto>,
    val extlinks: List<PatchLinkDto>,
    val notes: String?,
)

@Serializable
internal data class PatchLanguageDto(
    val lang: String,
    @SerialName("mtl") val machineTranslated: Boolean,
)

@Serializable
internal data class PatchedVisualNovelDto(
    val id: String,
    @SerialName("rtype") val completeness: String,
    @SerialName("olang") val originalLanguage: String,
    val aliases: List<String>,
    val titles: List<TitleDto>,
)

@Serializable
internal data class TitleDto(
    val title: String,
    val latin: String?,
)

@Serializable
internal data class PatchLinkDto(
    val label: String,
    val url: String,
)
