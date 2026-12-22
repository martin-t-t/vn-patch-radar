package io.github.martintt.vnpatchradar.core

/** A visual novel known to VNDB. [vndbId] includes its prefix, such as `v97`. */
data class VisualNovel(
    val vndbId: String,
    val title: String,
    val cover: Cover? = null,
) {
    init {
        require(VNDB_ID.matches(vndbId)) { "Not a VNDB visual novel ID: $vndbId" }
    }

    private companion object {
        val VNDB_ID = Regex("v[1-9][0-9]*")
    }
}

/** @property safe false when VNDB users rate the image as suggestive or explicit. */
data class Cover(
    val url: String,
    val safe: Boolean,
)
