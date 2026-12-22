package io.github.martintt.vnpatchradar.core.gamenative

import io.github.martintt.vnpatchradar.core.DetectionProblem
import io.github.martintt.vnpatchradar.core.DetectionResult
import io.github.martintt.vnpatchradar.core.GameDetector
import io.github.martintt.vnpatchradar.core.InstalledGame
import io.github.martintt.vnpatchradar.core.Store

/** The folder that the user shares between GameNative and this app. */
fun interface ExportFolder {
    suspend fun read(): ExportFolderContent
}

sealed interface ExportFolderContent {
    data object NotChosen : ExportFolderContent

    data object AccessLost : ExportFolderContent

    data class Files(
        val files: List<ExportFile>,
    ) : ExportFolderContent
}

/** @property content null when the file could not be read. */
data class ExportFile(
    val name: String,
    val content: String?,
)

/** True for files that GameNative writes for games of a store. Others are not worth reading. */
fun isGameNativeExport(fileName: String): Boolean = storeOf(fileName) != null

/**
 * Lists the games that GameNative exports through its Frontend Sync setting.
 *
 * It writes one file per installed game. The name is the title, with `_` for characters that file
 * names cannot have, and the content is an ID. This is not a documented format: it was read from
 * the source of GameNative 1.4.2.
 *
 * @param gameFolders where the games themselves are, on devices where patches can be installed.
 */
class GameNativeDetector(
    private val folder: ExportFolder,
    private val gameFolders: GameFolders? = null,
) : GameDetector {
    override suspend fun detectInstalledGames(): DetectionResult =
        when (val content = folder.read()) {
            ExportFolderContent.NotChosen -> {
                failed(DetectionProblem.FolderNotChosen)
            }

            ExportFolderContent.AccessLost -> {
                failed(DetectionProblem.FolderAccessLost)
            }

            is ExportFolderContent.Files -> {
                val found = readGames(content.files)
                found.copy(games = gameFolders?.addTo(found.games) ?: found.games)
            }
        }

    private fun failed(problem: DetectionProblem) = DetectionResult(emptyList(), listOf(problem))

    private fun readGames(files: List<ExportFile>): DetectionResult {
        val exports = files.filter { isGameNativeExport(it.name) }
        if (exports.isEmpty()) return failed(DetectionProblem.FolderEmpty)
        val games = exports.associateWith(::toGame)
        return DetectionResult(
            games =
                games.values
                    .filterNotNull()
                    .distinct()
                    .sortedBy { it.title.lowercase() },
            problems = games.filterValues { it == null }.keys.map { DetectionProblem.Unreadable(it.name) },
        )
    }

    private fun toGame(file: ExportFile): InstalledGame? {
        val store = storeOf(file.name) ?: return null
        val id = file.content?.trim()?.takeIf { ID.matches(it) }
        return when (store) {
            Store.STEAM -> id?.let { InstalledGame(store, it, file.title) }

            Store.GOG -> InstalledGame(store, id, file.title)

            // For the others, the ID is only a number in GameNative's own database.
            else -> InstalledGame(store, storeId = null, file.title)
        }
    }

    private val ExportFile.title get() = name.substringBeforeLast('.')

    private companion object {
        /** GameNative writes 0 when it does not know the ID. */
        val ID = Regex("[1-9][0-9]{0,18}")
    }
}

/** Leaves out `.pcgame`: GameNative 1.4.2 writes the list of Steam games there, instead of custom games. */
private fun storeOf(fileName: String): Store? =
    when (fileName.substringAfterLast('.', "").lowercase()) {
        "steam" -> Store.STEAM
        "gog" -> Store.GOG
        "epic" -> Store.EPIC
        "amazon" -> Store.AMAZON
        else -> null
    }
