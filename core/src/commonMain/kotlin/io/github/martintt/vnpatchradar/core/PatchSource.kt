package io.github.martintt.vnpatchradar.core

/** Finds the patches available for a visual novel. */
interface PatchSource {
    /** Shown to the user as the origin of a patch. */
    val name: String

    suspend fun findPatches(visualNovel: VisualNovel): List<Patch>
}
