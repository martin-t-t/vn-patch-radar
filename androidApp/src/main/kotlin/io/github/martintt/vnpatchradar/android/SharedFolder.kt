package io.github.martintt.vnpatchradar.android

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import androidx.core.content.edit
import androidx.core.net.toUri
import io.github.martintt.vnpatchradar.core.gamenative.ExportFile
import io.github.martintt.vnpatchradar.core.gamenative.ExportFolder
import io.github.martintt.vnpatchradar.core.gamenative.ExportFolderContent
import io.github.martintt.vnpatchradar.core.gamenative.isGameNativeExport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

/** The folder that the user picked. Android remembers the permission to read it, also after a restart. */
class SharedFolder(
    private val context: Context,
) : ExportFolder {
    private val resolver = context.contentResolver
    private val preferences = context.getSharedPreferences("gamenative", Context.MODE_PRIVATE)

    /** Remembers the [folder] that the folder picker returned, instead of the one before. */
    fun choose(folder: Uri) {
        resolver.takePersistableUriPermission(folder, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        resolver.persistedUriPermissions.map { it.uri }.filter { it != folder }.forEach {
            resolver.releasePersistableUriPermission(it, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        preferences.edit { putString(KEY, folder.toString()) }
    }

    override suspend fun read(): ExportFolderContent =
        withContext(Dispatchers.IO) {
            val folder = preferences.getString(KEY, null)?.toUri()
            when {
                folder == null -> {
                    ExportFolderContent.NotChosen
                }

                resolver.persistedUriPermissions.none { it.uri == folder && it.isReadPermission } -> {
                    ExportFolderContent.AccessLost
                }

                else -> {
                    listFiles(folder)?.let { ExportFolderContent.Files(it) } ?: ExportFolderContent.AccessLost
                }
            }
        }

    /** Null when the folder is gone. */
    private fun listFiles(folder: Uri): List<ExportFile>? {
        val children =
            DocumentsContract.buildChildDocumentsUriUsingTree(folder, DocumentsContract.getTreeDocumentId(folder))
        return attempt {
            resolver
                .query(children, arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    buildList {
                        while (cursor.moveToNext()) {
                            val name = cursor.getString(1).orEmpty()
                            if (isGameNativeExport(name)) add(ExportFile(name, readText(folder, cursor.getString(0))))
                        }
                    }
                }
        }
    }

    private fun readText(
        folder: Uri,
        documentId: String,
    ): String? =
        attempt {
            resolver.openInputStream(DocumentsContract.buildDocumentUriUsingTree(folder, documentId))?.use { stream ->
                // The files only hold a number, so anything longer is not one of them.
                val buffer = ByteArray(MAX_BYTES)
                String(buffer, 0, stream.read(buffer).coerceAtLeast(0))
            }
        }

    /** Null when the storage does not answer, as each provider fails in its own way. */
    private fun <T> attempt(action: () -> T?): T? =
        try {
            action()
        } catch (_: IOException) {
            null
        } catch (_: SecurityException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: IllegalStateException) {
            null
        }

    private companion object {
        const val KEY = "folder"
        const val MAX_BYTES = 64
    }
}
