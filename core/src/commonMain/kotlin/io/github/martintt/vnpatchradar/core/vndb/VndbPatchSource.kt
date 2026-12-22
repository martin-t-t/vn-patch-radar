package io.github.martintt.vnpatchradar.core.vndb

import io.github.martintt.vnpatchradar.core.Completeness
import io.github.martintt.vnpatchradar.core.Patch
import io.github.martintt.vnpatchradar.core.PatchLink
import io.github.martintt.vnpatchradar.core.PatchResult
import io.github.martintt.vnpatchradar.core.PatchSource
import io.github.martintt.vnpatchradar.core.PatchTarget
import io.github.martintt.vnpatchradar.core.TypeBasis
import io.github.martintt.vnpatchradar.core.db.PatchRadarDatabase
import io.github.martintt.vnpatchradar.core.isFresh
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours

/** Finds patches on VNDB, for Windows and Linux only. */
class VndbPatchSource(
    private val vndb: VndbClient,
    database: PatchRadarDatabase,
    private val clock: Clock = Clock.System,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
) : PatchSource {
    private val cache = PatchCache(database)

    override val name = "VNDB"

    override suspend fun findPatches(targets: List<PatchTarget>): PatchResult =
        withContext(dispatcher) {
            val now = clock.now()
            val ids = targets.map { it.visualNovel.vndbId }.distinct()
            val known = mutableMapOf<String, CachedPatches>()
            ids.forEach { id -> cache.load(id)?.let { known[id] = it } }

            var problem: VndbException? = null
            try {
                ids
                    .filterNot { id -> known[id]?.fetchedAt?.isFresh(now, MAX_AGE) ?: false }
                    .chunked(VndbClient.MAX_VISUAL_NOVELS_PER_REQUEST)
                    .forEach { batch ->
                        val found = vndb.findPatches(batch).mapValues { (_, patches) -> patches.filter(::isUsable) }
                        cache.save(found, now)
                        found.forEach { (id, patches) -> known[id] = CachedPatches(patches, now) }
                    }
            } catch (e: VndbException) {
                problem = e
            }

            val patches = mutableMapOf<PatchTarget, List<Patch>>()
            targets.forEach { target ->
                known[target.visualNovel.vndbId]?.let { patches[target] = describe(it.patches, target) }
            }
            PatchResult(patches, problem)
        }

    /** Patches without any platform are kept, as they may well work. */
    private fun isUsable(patch: PatchDto) = patch.platforms.isEmpty() || patch.platforms.any { it in PLATFORMS }

    private fun describe(
        patches: List<PatchDto>,
        target: PatchTarget,
    ): List<Patch> {
        val matcher = EditionMatcher(target)
        return patches
            .map { it.toPatch(target, matcher) }
            .sortedWith(
                compareBy<Patch> { it.type }
                    .thenBy { it.editionMatch }
                    .thenByDescending { it.released.orEmpty() },
            )
    }

    private fun PatchDto.toPatch(
        target: PatchTarget,
        matcher: EditionMatcher,
    ): Patch {
        val editionMatch = matcher.match(this)
        return Patch(
            id = id,
            title = title,
            released = released?.takeUnless { it == "TBA" },
            languages = languages.mapTo(mutableSetOf()) { it.lang },
            machineTranslated = languages.isNotEmpty() && languages.all { it.machineTranslated },
            type = classify(this, target, editionMatch),
            typeBasis = if (target.installedReleases.isEmpty()) TypeBasis.GUESSED else TypeBasis.INFERRED,
            editionMatch = editionMatch,
            completeness =
                when (vns.find { it.id == target.visualNovel.vndbId }?.completeness) {
                    "partial" -> Completeness.PARTIAL
                    "trial" -> Completeness.TRIAL
                    else -> Completeness.COMPLETE
                },
            official = official,
            adult = hasEro,
            platforms = platforms.toSet(),
            notes = notes?.let(::plainTextNotes)?.ifEmpty { null },
            links =
                extlinks.map { PatchLink(it.label, it.url, archived = ARCHIVE.containsMatchIn(it.url)) } +
                    PatchLink("VNDB", "https://vndb.org/$id"),
            source = name,
        )
    }

    private companion object {
        val MAX_AGE = 24.hours
        val PLATFORMS = setOf("win", "lin")
        val ARCHIVE = Regex("^https?://web\\.archive\\.org/", RegexOption.IGNORE_CASE)
    }
}
