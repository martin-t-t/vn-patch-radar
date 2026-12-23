package io.github.martintt.vnpatchradar.patcher

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.UncheckedIOException
import java.nio.channels.FileChannel
import java.nio.channels.OverlappingFileLockException
import java.nio.file.DirectoryNotEmptyException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.StandardOpenOption
import java.util.zip.CRC32
import kotlin.io.path.exists
import kotlin.io.path.isDirectory
import kotlin.io.path.isRegularFile
import kotlin.io.path.relativeTo

/**
 * A patch that was installed.
 *
 * @property gameKey and [patchId] are what was given to [PatchInstaller.install].
 * @property halfUndone true when undoing it failed, for example because the game was running. Undo it again.
 */
data class InstalledPatch(
    val id: Int,
    val gameKey: String,
    val patchId: String,
    val title: String,
    val halfUndone: Boolean,
)

/** How many files of the game an installer changed. */
data class ProgramChanges(
    val added: Int,
    val replaced: Int,
    val removed: Int,
)

sealed interface UndoResult {
    data object Done : UndoResult

    /** Nothing was done, because these files are no longer those of the patch. The game may have been updated. */
    data class ChangedSince(
        val files: List<String>,
    ) : UndoResult

    /** Nothing was done, because these patches were installed over it. They have to be undone first. */
    data class CoveredBy(
        val patches: List<InstalledPatch>,
    ) : UndoResult
}

/**
 * Installs patches into the folders of games, and undoes that.
 *
 * Files are first unpacked next to the game and the originals are backed up. Only then does the game change, one whole
 * file at a time. A record on disk says what is going on, so that [recover] can clean up after a crash.
 *
 * @param storage a folder of its own for the records and backups.
 * @param onStep called before each step that changes files, for tests.
 */
class PatchInstaller internal constructor(
    private val storage: Path,
    private val onStep: () -> Unit,
) {
    constructor(storage: Path) : this(storage, onStep = {})

    private val records = InstallRecords(storage)
    private val mutex = Mutex()

    /** Says what installing the archive would change. Changes nothing itself. */
    suspend fun plan(
        archive: Path,
        game: Path,
        layout: Layout = Layout(),
    ): InstallPlan =
        withContext(Dispatchers.IO) {
            if (!game.isDirectory()) throw PatchException.GameFolderMissing()
            PatchArchive.open(archive).use { planInstall(archive, it.files, game, layout) }
        }

    /**
     * Finds out where the archive probably belongs in the game.
     *
     * @throws PatchException.NeedsProgram when its files are not to be copied.
     */
    suspend fun suggest(
        archive: Path,
        game: Path,
    ): LayoutSuggestion =
        withContext(Dispatchers.IO) {
            if (!game.isDirectory()) throw PatchException.GameFolderMissing()
            val patch = PatchArchive.open(archive).use { it.files.map { file -> safeParts(file.name) } }
            val gameFiles = mutableListOf<List<String>>()
            val gameFolders = mutableListOf<List<String>>()
            // Does not follow links.
            Files.walk(game).use { paths ->
                paths.iterator().forEach { path ->
                    ensureActive()
                    val parts = path.relativeTo(game).map { it.toString() }
                    when {
                        path == game || parts.first() == STAGING_FOLDER -> Unit
                        path.isDirectory(LinkOption.NOFOLLOW_LINKS) -> gameFolders += parts
                        else -> gameFiles += parts
                    }
                }
            }
            val (layout, isCertain) = suggestLayout(patch, gameFiles, gameFolders)
            val gameNames = gameFiles.filter { it.size == 1 }.map { it.single().lowercase() }.toSet()
            programsNeeded(patch.map { it.joinToString("/") }, gameNames, isCertain)
                ?.let { throw PatchException.NeedsProgram(it) }
            LayoutSuggestion(
                layout,
                isCertain,
                foldersOf(patch),
                gameFolders.map { it.joinToString("/") }.sortedBy { it.lowercase() },
            )
        }

    fun installed(): List<InstalledPatch> =
        records.load().filter { it.state == InstallState.INSTALLED || it.state == InstallState.UNDOING }.map(::toPatch)

    private fun toPatch(record: InstallRecord) =
        with(record) { InstalledPatch(number, gameKey, patchId, title, halfUndone = state == InstallState.UNDOING) }

    /**
     * Installs what the [plan] says. When this fails or is cancelled, the game is put back as it was.
     *
     * @param onProgress gets the number of unpacked bytes and the total.
     */
    suspend fun install(
        plan: InstallPlan,
        gameKey: String,
        patchId: String,
        title: String,
        onProgress: (Long, Long) -> Unit = { _, _ -> },
    ): InstalledPatch =
        exclusively {
            val game = plan.game
            if (!game.isDirectory()) throw PatchException.GameFolderMissing()
            PatchArchive.open(plan.archive).use { archive ->
                if (planInstall(plan.archive, archive.files, game, plan.layout) !=
                    plan
                ) {
                    throw PatchException.PlanOutdated()
                }
                checkSpace(plan)
                var record =
                    InstallRecord(
                        records.nextNumber(),
                        gameKey,
                        game.toRealPath().toString(),
                        patchId,
                        title,
                        InstallState.PREPARING,
                    )
                try {
                    records.save(record)
                    val staged = unpack(archive, plan, onProgress)
                    val changes = backUp(record, plan, staged)
                    if (changes.isEmpty()) throw PatchException.AlreadyThere()
                    val changedPaths = changes.map { it.path }.toSet()
                    record =
                        record.copy(
                            state = InstallState.APPLYING,
                            files = changes,
                            sameFiles = plan.files.map { it.target }.filterNot { it in changedPaths },
                            newFolders = newFolders(plan),
                        )
                    onStep()
                    records.save(record)
                    apply(record)
                    deleteStaging(game)
                    onStep()
                    record = record.copy(state = InstallState.INSTALLED)
                    records.save(record)
                } catch (e: Throwable) {
                    // If this fails too, the record is still there for recover().
                    withContext(NonCancellable) {
                        try {
                            putBack(record)
                        } catch (second: Exception) {
                            e.addSuppressed(second)
                        }
                    }
                    throw e
                }
                toPatch(record)
            }
        }

    /** How many bytes [installWith] has to copy. */
    suspend fun sizeOf(game: Path): Long =
        withContext(Dispatchers.IO) {
            if (!game.isDirectory()) throw PatchException.GameFolderMissing()
            contentOf(game).files.sumOf { Files.size(game.resolve(it)) }
        }

    /**
     * Lets an installer change the game. Nobody knows before what it will do, so the whole game is backed up first.
     * Afterwards, only the files that it changed are kept.
     *
     * When this is cancelled while the installer runs, [recover] does the rest.
     *
     * @param archive is unpacked into a folder of its own until the installer is done.
     * @param onProgress gets the number of copied bytes and the total.
     * @param run starts the installer and returns once it is done. Gets the folder with the unpacked [archive].
     * @return what changed, or null when nothing did.
     */
    suspend fun installWith(
        game: Path,
        gameKey: String,
        patchId: String,
        title: String,
        archive: Path? = null,
        onProgress: (Long, Long) -> Unit = { _, _ -> },
        run: suspend (Path?) -> Unit,
    ): ProgramChanges? =
        exclusively {
            if (!game.isDirectory()) throw PatchException.GameFolderMissing()
            val realGame = game.toRealPath()
            val content = contentOf(realGame)
            val unpackedSize = archive?.let { file -> PatchArchive.open(file).use { it.files.sumOf { it.size } } } ?: 0
            val total = content.files.sumOf { Files.size(realGame.resolve(it)) } + unpackedSize
            val missing = total - storage.toFile().usableSpace
            if (missing > 0) throw PatchException.NotEnoughSpace(missing)
            var record =
                InstallRecord(records.nextNumber(), gameKey, "$realGame", patchId, title, InstallState.PREPARING)
            val unpacked = archive?.let { records.backup(record, UNPACKED) }
            try {
                records.save(record)
                var done = 0L
                if (archive != null && unpacked != null) {
                    unpackAll(archive, unpacked) {
                        done += it
                        onProgress(done, total)
                    }
                }
                val originals =
                    content.files.mapIndexed { index, path ->
                        onStep()
                        val hash =
                            copyQuickly(realGame.resolve(path), records.backup(record, "$index")) {
                                done += it
                                onProgress(done, total)
                            }
                        OriginalFile(path, hash, "$index")
                    }
                record =
                    record.copy(
                        state = InstallState.RUNNING,
                        originals = originals,
                        originalFolders = content.folders,
                    )
                onStep()
                records.save(record)
            } catch (e: Throwable) {
                // The game was not touched yet.
                records.delete(record)
                throw e
            }
            try {
                run(unpacked)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // It may have done something before it failed.
                keepChanges(record)
                throw e
            }
            keepChanges(record)
        }

    private suspend fun unpackAll(
        archive: Path,
        folder: Path,
        onBlock: (Int) -> Unit,
    ) = PatchArchive.open(archive).use { opened ->
        Files.createDirectories(folder)
        val targets = planInstall(archive, opened.files, folder, Layout()).files.associate { it.source to it.target }
        opened.read { file, input ->
            onStep()
            val target = folder.resolve(targets.getValue(file.name))
            Files.createDirectories(target.parent)
            Files.newOutputStream(target).use { output ->
                unpackTo(output, file, input) { _, count -> onBlock(count) }
            }
            // Archives made on Windows do not say which files are programs.
            target.toFile().setExecutable(true)
        }
    }

    private class GameContent(
        val files: List<String>,
        val folders: List<String>,
    )

    /** Leaves out links, whose targets do not belong to the game. */
    private suspend fun contentOf(game: Path): GameContent {
        val files = mutableListOf<String>()
        val folders = mutableListOf<String>()
        try {
            Files.walk(game).use { paths ->
                paths.iterator().forEach { path ->
                    currentCoroutineContext().ensureActive()
                    val parts = path.relativeTo(game).map { "$it" }
                    when {
                        path == game || parts.first() == STAGING_FOLDER -> Unit
                        path.isDirectory(LinkOption.NOFOLLOW_LINKS) -> folders += parts.joinToString("/")
                        path.isRegularFile(LinkOption.NOFOLLOW_LINKS) -> files += parts.joinToString("/")
                    }
                }
            }
        } catch (e: UncheckedIOException) {
            throw checkNotNull(e.cause)
        }
        return GameContent(files, folders)
    }

    /** Compares the game with its backup, and turns the record into that of an installed patch. */
    private suspend fun keepChanges(record: InstallRecord): ProgramChanges? {
        val game = Paths.get(record.game)
        if (!game.isDirectory()) throw PatchException.GameFolderMissing()
        // What is still in use stays until the patch is undone.
        records.backup(record, UNPACKED).toFile().deleteRecursively()
        val content = contentOf(game)
        val originals = record.originals.associateBy { it.path }
        val listed = content.files.toSet()
        // On Windows, an installer may have replaced a file by one whose name only differs in upper and lower case.
        val renamed =
            record.originals
                .map { it.path }
                .filter { it !in listed && game.resolve(it).isRegularFile(LinkOption.NOFOLLOW_LINKS) }
                .associateBy { it.lowercase() }
        val files = content.files.map { if (it in originals) it else renamed[it.lowercase()] ?: it }
        val current = files.toSet()
        val removed =
            record.originals.filterNot { it.path in current }.map { ChangedFile(it.path, null, it.hash, it.backup) }
        val written =
            files.mapNotNull { path ->
                val old = originals[path]
                val hash = hashOf(game.resolve(path))
                if (hash == null ||
                    hash == old?.hash
                ) {
                    null
                } else {
                    ChangedFile(path, hash, old?.hash, old?.backup.orEmpty())
                }
            }
        val changes = removed + written
        if (changes.isEmpty()) {
            onStep()
            records.delete(record)
            return null
        }
        val folders = record.originalFolders.toSet()
        val installed =
            record.copy(
                state = InstallState.INSTALLED,
                files = changes,
                newFolders = content.folders.filterNot { it in folders }.sortedBy { path -> path.count { it == '/' } },
                originals = emptyList(),
                originalFolders = emptyList(),
            )
        onStep()
        records.save(installed)
        val needed = changes.map { it.backup }.toSet()
        record.originals.filterNot { it.backup in needed }.forEach {
            onStep()
            Files.deleteIfExists(records.backup(record, it.backup))
        }
        return ProgramChanges(
            added = written.count { it.oldHash == null },
            replaced = written.count { it.oldHash != null },
            removed = removed.size,
        )
    }

    /** Returns the hash of each unpacked file, in the order of the plan. */
    private suspend fun unpack(
        archive: PatchArchive,
        plan: InstallPlan,
        onProgress: (Long, Long) -> Unit,
    ): List<String> {
        val staging = emptyStaging(plan.game)
        val indexes = plan.files.withIndex().associate { (index, file) -> file.source to index }
        val hashes = arrayOfNulls<String>(plan.files.size)
        val total = plan.files.sumOf { it.size }
        var done = 0L
        archive.read { file, input ->
            val index = indexes[file.name] ?: return@read
            onStep()
            writeSafely(staging.resolve("$index")) { output ->
                hashes[index] =
                    unpackTo(output, file, input) { _, count ->
                        done += count
                        onProgress(done, total)
                    }
            }
        }
        return hashes.map { it ?: throw PatchException.DamagedArchive() }
    }

    /** Copies the files that will be replaced. Leaves out files that the game has already. */
    private suspend fun backUp(
        record: InstallRecord,
        plan: InstallPlan,
        staged: List<String>,
    ): List<ChangedFile> =
        plan.files.mapIndexedNotNull { index, file ->
            val change = ChangedFile(file.target, staged[index], oldHash = null, backup = "$index")
            if (!file.replaces) return@mapIndexedNotNull change
            onStep()
            val backup = records.backup(record, change.backup)
            val oldHash = copySafely(plan.game.resolve(file.target), backup)
            if (oldHash == change.newHash) {
                Files.delete(backup)
                null
            } else {
                change.copy(oldHash = oldHash)
            }
        }

    private fun newFolders(plan: InstallPlan): List<String> =
        plan.files
            .flatMap { file ->
                val parts = file.target.split('/').dropLast(1)
                parts.indices.map { parts.take(it + 1).joinToString("/") }
            }.distinct()
            .filterNot { plan.game.resolve(it).exists() }
            .sortedBy { path -> path.count { it == '/' } }

    private fun apply(record: InstallRecord) {
        val game = Paths.get(record.game)
        record.newFolders.forEach {
            onStep()
            Files.createDirectories(game.resolve(it))
        }
        record.files.forEach {
            onStep()
            // The backup has the same number as the unpacked file.
            moveInPlace(staging(game).resolve(it.backup), game.resolve(it.path))
        }
    }

    /**
     * Puts the game back as it was before the patch.
     *
     * @param leaveChanged goes on when files were changed since, and leaves those as they are.
     */
    suspend fun undo(
        id: Int,
        leaveChanged: Boolean = false,
    ): UndoResult =
        exclusively {
            val all = records.load()
            var record =
                all.find { it.number == id && (it.state == InstallState.INSTALLED || it.state == InstallState.UNDOING) }
                    ?: throw PatchException.NotInstalled()
            if (!Paths.get(record.game).isDirectory()) throw PatchException.GameFolderMissing()

            val paths = record.files.map { it.path.lowercase() }.toSet()
            val covering =
                all.filter { later ->
                    later.number > id && later.game == record.game &&
                        (later.files.map { it.path } + later.sameFiles).any { it.lowercase() in paths }
                }
            if (covering.isNotEmpty()) return@exclusively UndoResult.CoveredBy(covering.map(::toPatch))

            val changed = record.files.filter { stateOf(record, it) == FileState.OTHER }
            if (changed.isNotEmpty() && !leaveChanged) {
                return@exclusively UndoResult.ChangedSince(changed.map { it.path })
            }
            record = record.copy(state = InstallState.UNDOING, files = record.files - changed.toSet())
            checkBackups(record)
            onStep()
            records.save(record)
            putBack(record)
            UndoResult.Done
        }

    /**
     * Cleans up after the app or the device stopped during an install or undo. To be called when the app starts.
     *
     * @return the titles of patches that could not be cleaned up. Their backups are kept.
     */
    suspend fun recover(): List<String> {
        if (records.load().all { it.state == InstallState.INSTALLED } &&
            records.leftovers().isEmpty()
        ) {
            return emptyList()
        }
        return try {
            exclusively {
                records.leftovers().forEach { it.toFile().deleteRecursively() }
                // The last one first, because it may lie over another.
                records.load().filter { it.state != InstallState.INSTALLED }.reversed().mapNotNull { record ->
                    try {
                        // What an installer did stays, so that the user can decide about it.
                        if (record.state == InstallState.RUNNING) keepChanges(record) else putBack(record)
                        null
                    } catch (_: IOException) {
                        record.title
                    } catch (_: PatchException) {
                        record.title
                    }
                }
            }
        } catch (_: PatchException.Busy) {
            // Then it is not a leftover: another window is working on it.
            emptyList()
        }
    }

    private enum class FileState { OLD, NEW, OTHER }

    private suspend fun stateOf(
        record: InstallRecord,
        file: ChangedFile,
    ): FileState =
        when (hashOf(Paths.get(record.game).resolve(file.path))) {
            file.oldHash -> FileState.OLD

            file.newHash -> FileState.NEW

            // A replaced file that is gone can be put back without losing anything.
            null -> FileState.NEW

            else -> FileState.OTHER
        }

    private suspend fun checkBackups(record: InstallRecord) =
        record.files.filter { it.oldHash != null && stateOf(record, it) == FileState.NEW }.forEach {
            if (hashOf(records.backup(record, it.backup)) != it.oldHash) throw PatchException.BackupDamaged(it.path)
        }

    /** Can be repeated until it succeeds. Only then, the record and the backup are deleted. */
    private suspend fun putBack(record: InstallRecord) {
        val game = Paths.get(record.game)
        if (record.state != InstallState.PREPARING) {
            if (!game.isDirectory()) throw PatchException.GameFolderMissing()
            checkBackups(record)
            val staging = emptyStaging(game)
            var unclear: String? = null
            record.files.forEach { file ->
                val target = game.resolve(file.path)
                when (stateOf(record, file)) {
                    FileState.OLD -> {
                        return@forEach
                    }

                    FileState.NEW -> {
                        onStep()
                        if (file.oldHash == null) {
                            Files.deleteIfExists(target)
                        } else {
                            val copy = staging.resolve(file.backup)
                            copySafely(records.backup(record, file.backup), copy)
                            Files.createDirectories(target.parent)
                            moveInPlace(copy, target)
                        }
                    }

                    FileState.OTHER -> {
                        unclear = file.path
                    }
                }
            }
            // Something else changed this file. Its backup may still be needed.
            unclear?.let { throw PatchException.Conflict(it) }
            record.newFolders.reversed().forEach {
                try {
                    Files.deleteIfExists(game.resolve(it))
                } catch (_: DirectoryNotEmptyException) {
                    // The game or the user has put something there.
                }
            }
        }
        if (game.isDirectory()) deleteStaging(game)
        onStep()
        records.delete(record)
    }

    private fun checkSpace(plan: InstallPlan) {
        val unpacked = plan.files.sumOf { it.size }
        val replaced = plan.files.filter { it.replaces }.sumOf { Files.size(plan.game.resolve(it.target)) }
        Files.createDirectories(storage)
        val gameDisk = plan.game.toFile()
        val storageDisk = storage.toFile()
        // There is no way to ask on all systems whether two folders are on the same disk.
        val isSameDisk =
            gameDisk.totalSpace == storageDisk.totalSpace && gameDisk.usableSpace == storageDisk.usableSpace
        val missing =
            if (isSameDisk) {
                unpacked + replaced - gameDisk.usableSpace
            } else {
                maxOf(unpacked - gameDisk.usableSpace, replaced - storageDisk.usableSpace)
            }
        if (missing > 0) throw PatchException.NotEnoughSpace(missing)
    }

    private fun staging(game: Path) = game.resolve(STAGING_FOLDER)

    private fun emptyStaging(game: Path): Path {
        deleteStaging(game)
        return Files.createDirectory(staging(game))
    }

    private fun deleteStaging(game: Path) {
        staging(game).toFile().deleteRecursively()
    }

    /** Runs one change at a time, also when the app was started twice. */
    private suspend fun <T> exclusively(change: suspend () -> T): T =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                Files.createDirectories(storage)
                FileChannel
                    .open(storage.resolve("lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE)
                    .use { channel ->
                        val lock =
                            try {
                                channel.tryLock()
                            } catch (_: OverlappingFileLockException) {
                                null
                            }
                        lock ?: throw PatchException.Busy()
                        change()
                    }
            }
        }
}

/** Next to the backups, which have numbers. */
private const val UNPACKED = "unpacked"

/** Writes the content of the [file] and returns its hash. Throws when it is not what the archive promised. */
internal suspend fun unpackTo(
    output: OutputStream,
    file: ArchiveFile,
    input: InputStream,
    onBlock: (ByteArray, Int) -> Unit,
): String {
    val hash = Sha256()
    val crc = CRC32()
    var size = 0L
    ArchiveInput(input).forEachBlock { bytes, count ->
        size += count
        // Otherwise a manipulated archive could fill the disk.
        if (size > file.size) throw PatchException.DamagedArchive()
        hash.add(bytes, count)
        crc.update(bytes, 0, count)
        output.write(bytes, 0, count)
        onBlock(bytes, count)
    }
    if (size != file.size || (file.crc != null && file.crc != crc.value)) throw PatchException.DamagedArchive()
    return hash.result()
}
