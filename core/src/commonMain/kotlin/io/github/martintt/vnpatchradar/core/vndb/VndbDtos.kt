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
)

@Serializable
internal data class ReleasePageDto(
    val results: List<ReleaseDto>,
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
)

@Serializable
internal data class ExtlinkDto(
    val name: String,
    val id: String,
)
