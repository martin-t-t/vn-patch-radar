package io.github.martintt.vnpatchradar.core

import io.github.martintt.vnpatchradar.core.identify.StoreRelease

/** Finds the patches available for visual novels. */
interface PatchSource {
    /** Shown to the user as the origin of a patch. */
    val name: String

    suspend fun findPatches(targets: List<PatchTarget>): PatchResult
}

/**
 * An installed visual novel to find patches for.
 *
 * @property store where the game was installed from.
 * @property installedReleases the releases that the installed game can be; empty when unknown.
 */
data class PatchTarget(
    val visualNovel: VisualNovel,
    val store: Store,
    val installedReleases: List<StoreRelease>,
)

/**
 * @property patches the patches of each target, in the order to show them. A target is missing
 *   when nothing is known about it yet, which differs from having no patches.
 * @property problem why the source could not be asked about every target that needed it. The
 *   patches then come from the cache, however old, where there are any.
 */
data class PatchResult(
    val patches: Map<PatchTarget, List<Patch>>,
    val problem: Exception?,
)
