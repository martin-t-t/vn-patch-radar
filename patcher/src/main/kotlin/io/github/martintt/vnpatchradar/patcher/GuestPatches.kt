package io.github.martintt.vnpatchradar.patcher

import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.util.Properties
import kotlin.io.path.createDirectories
import kotlin.io.path.createParentDirectories
import kotlin.io.path.deleteRecursively
import kotlin.io.path.exists
import kotlin.io.path.fileSize
import kotlin.io.path.inputStream
import kotlin.io.path.isDirectory
import kotlin.io.path.isRegularFile
import kotlin.io.path.name
import kotlin.io.path.outputStream
import kotlin.io.path.readText
import kotlin.io.path.writeBytes

/** What the scripts of a [GuestPatch] did last. */
enum class GuestStatus(
    internal val text: String,
) {
    /** None of them ran, or one is still running. */
    WAITING(""),
    INSTALLED("installed"),

    /** Nothing in the game had the name of a file of the patch. */
    ONLY_ADDED("added"),

    /** The program of the patch reported a problem, which does not have to mean much. */
    UNCERTAIN("check"),
    NO_GAME("no-game"),
    FAILED("failed"),
    UNDONE("undone"),
    UNDO_NO_GAME("undo-no-game"),
    UNDO_FAILED("undo-failed"),
}

/**
 * A patch that is ready to be installed from inside GameNative.
 *
 * @property folder the name of the folder with its scripts.
 * @property program the one that the user has to go through, or null when the files are put into the game.
 * @property tool the program of the patch that the script uses to change files.
 * @property mayBeInstalled false when the game is certainly as it was.
 */
data class GuestPatch(
    val id: Int,
    val folder: String,
    val gameKey: String,
    val patchId: String,
    val title: String,
    val program: String?,
    val tool: String?,
    val status: GuestStatus,
    val mayBeInstalled: Boolean,
)

/**
 * Prepares patches for games that only GameNative can change. Programs that run in the container of the game see its
 * files, and the downloads as drive D. So a script next to the patch does the work, and leaves a note about it.
 *
 * @param root the folder for the patches, inside the downloads.
 */
class GuestPatches internal constructor(
    private val root: () -> Path,
    private val places: List<String>,
) {
    constructor(root: () -> Path) : this(root, GAME_DRIVES.map { "$it:" })

    fun all(): List<GuestPatch> {
        val folder = root()
        if (!folder.isDirectory()) return emptyList()
        return Files
            .newDirectoryStream(folder)
            .use { it.toList() }
            .mapNotNull(::read)
            .sortedBy { it.id }
    }

    fun find(id: Int): GuestPatch? = all().find { it.id == id }

    private fun read(folder: Path): GuestPatch? {
        val file = folder.resolve(ABOUT)
        if (!file.isRegularFile()) return null
        return try {
            val about = Properties().apply { file.inputStream().use(::load) }
            GuestPatch(
                about.getProperty("id")?.toIntOrNull() ?: return null,
                folder.name,
                about.getProperty("game") ?: return null,
                about.getProperty("patch").orEmpty(),
                about.getProperty("title").orEmpty(),
                about.getProperty("program"),
                about.getProperty("tool"),
                statusOf(folder),
                mayBeInstalled = folder.resolve("backup.txt").exists(),
            )
        } catch (_: IOException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private fun statusOf(folder: Path): GuestStatus {
        val file = folder.resolve("status.txt")
        val text = if (file.isRegularFile()) file.readText().trim() else ""
        return GuestStatus.entries.find { it.text == text } ?: GuestStatus.WAITING
    }

    /**
     * Unpacks the [file]. Nothing is left of it when this fails or is cancelled.
     *
     * @param name of the game, for the folder.
     * @param onProgress gets the number of bytes so far, and of all.
     */
    suspend fun prepare(
        file: Path,
        name: String,
        gameKey: String,
        patchId: String,
        title: String,
        onProgress: (Long, Long) -> Unit = { _, _ -> },
    ): GuestPatch {
        val old = all()
        // It would back up files of the patch.
        if (old.any { it.mayBeInstalled && it.gameKey == gameKey && it.patchId == patchId && it.title == title }) {
            throw PatchException.AlreadyThere()
        }
        old.filterNot { it.mayBeInstalled }.forEach { delete(root().resolve(it.folder)) }
        val id = (old.maxOfOrNull { it.id } ?: 0) + 1
        val short =
            name
                .replace(Regex("[^A-Za-z0-9]+"), "-")
                .trim('-')
                .take(MAX_NAME)
                .trim('-')
        val folder = root().resolve(if (short.isEmpty()) "$id" else "$id-$short")
        folder.createDirectories()
        try {
            val content = folder.resolve("patch")
            val work =
                if (ArchiveFormat.of(file) == ArchiveFormat.EXE) {
                    checkSpace(folder, file.fileSize())
                    copyQuickly(file, content.resolve(PROGRAM).createParentDirectories()) {}
                    GuestWork.Program(PROGRAM)
                } else {
                    PatchArchive.open(file).use { unpack(it, folder, content, onProgress) }
                }
            val scripts = GuestScripts(work, folder.name, places)
            folder.resolve("install.bat").writeBytes(scripts.install().toByteArray(Charsets.US_ASCII))
            folder.resolve("undo.bat").writeBytes(scripts.undo().toByteArray(Charsets.US_ASCII))
            val about =
                Properties().apply {
                    put("id", "$id")
                    put("game", gameKey)
                    put("patch", patchId)
                    put("title", title)
                    (work as? GuestWork.Files)?.tool?.let { put("tool", it.substringAfterLast('/')) }
                    if (work is GuestWork.Program) {
                        put("program", if (work.path == PROGRAM) file.name else work.path.substringAfterLast('/'))
                    }
                }
            // Last, because the folder counts from then on.
            folder.resolve(ABOUT).outputStream().use { about.store(it, null) }
            return checkNotNull(read(folder))
        } catch (e: Throwable) {
            delete(folder)
            throw e
        }
    }

    private suspend fun unpack(
        archive: PatchArchive,
        folder: Path,
        content: Path,
        onProgress: (Long, Long) -> Unit,
    ): GuestWork {
        val paths = archive.files.associateWith { safeParts(it.name) }
        val work = workFor(paths.values.map { it.joinToString("/") })
        val total = archive.files.sumOf { it.size }
        checkSpace(folder, total)
        var done = 0L
        archive.read { file, input ->
            val target = content.resolve(paths.getValue(file).joinToString("/")).createParentDirectories()
            target.outputStream().use { output ->
                unpackTo(output, file, input) { _, count ->
                    done += count
                    onProgress(done, total)
                }
            }
        }
        return work
    }

    private fun checkSpace(
        folder: Path,
        size: Long,
    ) {
        // Android refuses Files.getFileStore to every app.
        val missing = size + SPARE - folder.toFile().usableSpace
        if (missing > 0) throw PatchException.NotEnoughSpace(missing)
    }

    @OptIn(kotlin.io.path.ExperimentalPathApi::class)
    private fun delete(folder: Path) = folder.deleteRecursively()

    private companion object {
        const val ABOUT = "about.properties"
        const val PROGRAM = "setup.exe"
        const val MAX_NAME = 24
        const val SPARE = 50_000_000L
    }
}

private val XDELTA = Regex("""xdelta3?.*\.exe""", RegexOption.IGNORE_CASE)
private val XDELTA_ENDINGS = setOf("xdelta", "xdelta3", "vcdiff")

/** What `cmd` gives a meaning, even between quotes. Other alphabets depend on settings of Wine. */
private val PLAIN = Regex("""[ -~&&[^%!^"]]+""")

/** More would only make the script slow. */
private const val MAX_ROOTS = 12

/** Decides how the script installs a patch with these files. The script itself finds out where they belong. */
internal fun workFor(paths: List<String>): GuestWork {
    if (paths.isEmpty()) throw PatchException.NothingToInstall()
    val tool = paths.find { XDELTA.matches(it.substringAfterLast('/')) }
    val differences = paths.filter { it.ending in DIFFERENCES }
    val canChange = tool != null && differences.all { it.ending in XDELTA_ENDINGS }
    if (differences.isNotEmpty() && canChange) return files(paths, tool)
    val programs = programsNeeded(paths, emptySet(), fits = differences.isEmpty() && paths.any { it.isGameData })
    if (programs == null) return files(paths, tool = null)
    val program =
        programs.find { it.endsWith(".exe", ignoreCase = true) } ?: throw PatchException.NeedsProgram(emptyList())
    return GuestWork.Program(program.also(::checkName))
}

/** An installer needs no help with these, so somebody who packs both means them to be copied. */
private val String.isGameData get() = ending in setOf("xp3", "arc", "rpa", "pak", "npa", "int", "ypf")

private fun checkName(path: String) {
    if (!PLAIN.matches(path)) throw PatchException.UnsupportedName(path)
}

private fun files(
    paths: List<String>,
    tool: String?,
): GuestWork.Files {
    val useful = paths.filter { PLAIN.matches(it) || it.ending !in DOCUMENTS }
    useful.forEach(::checkName)
    val folders = listOf("") + foldersOf(useful.map { it.split('/') }).sortedBy { path -> path.count { it == '/' } }
    val roots =
        folders
            .mapNotNull { folder -> rootIn(folder, useful, tool != null) }
            .take(MAX_ROOTS)
            .ifEmpty { throw PatchException.NothingToInstall() }
    // The last folder around everything that has more than one thing in it.
    val around = roots.indexOfLast { root -> root.files.size == roots.first().files.size && !isOnlyFolder(root) }
    return GuestWork.Files(roots, fallback = if (tool == null) around.coerceAtLeast(0) else null, tool)
}

private fun isOnlyFolder(root: GuestRoot) =
    root.files.all { '/' in it.target } && root.files
        .map { it.target.substringBefore('/') }
        .distinct()
        .size == 1

/** @return null for a folder that cannot be the right one. */
private fun rootIn(
    folder: String,
    paths: List<String>,
    needsDifference: Boolean,
): GuestRoot? {
    val prefix = if (folder.isEmpty()) "" else "$folder/"
    val files =
        paths.filter { it.startsWith(prefix) }.map { path ->
            val target = path.removePrefix(prefix)
            val isDifference = needsDifference && path.ending in XDELTA_ENDINGS
            GuestFile(path, if (isDifference) target.substringBeforeLast('.') else target, isDifference)
        }
    if (needsDifference && files.none { it.isDifference }) return null
    return GuestRoot(folder, files)
}
