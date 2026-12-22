package io.github.martintt.vnpatchradar.android

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import android.provider.Settings
import androidx.core.net.toUri
import io.github.martintt.vnpatchradar.ui.FileAccess
import java.io.File
import java.nio.file.Path

/** GameNative and its Gold edition. Also listed in the manifest. */
internal val GAME_NATIVE = listOf("app.gamenative", "app.gamenative.gold")

/** The files on this device that are not private to an app. */
internal class DeviceStorage(
    private val context: Context,
) {
    fun access(): FileAccess =
        when {
            Build.VERSION.SDK_INT < Build.VERSION_CODES.R -> FileAccess.UNSUPPORTED
            gameNativeIsPrivate() -> FileAccess.PRIVATE_GAMES
            Environment.isExternalStorageManager() -> FileAccess.ALLOWED
            else -> FileAccess.MISSING
        }

    /**
     * GameNative has two editions. The one that cannot ask for access to all files keeps games in its
     * private folder, and could not read what this app adds to a game.
     */
    private fun gameNativeIsPrivate(): Boolean {
        val installed =
            GAME_NATIVE.mapNotNull {
                try {
                    context.packageManager.getPackageInfo(it, PackageManager.GET_PERMISSIONS)
                } catch (_: PackageManager.NameNotFoundException) {
                    null
                }
            }
        return installed.isNotEmpty() &&
            installed.none { Manifest.permission.MANAGE_EXTERNAL_STORAGE in it.requestedPermissions.orEmpty() }
    }

    fun accessSettings() =
        Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, "package:${context.packageName}".toUri())

    fun downloads(): Path = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).toPath()

    /** The internal storage, SD cards and USB drives. */
    fun volumes(): List<Path> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return emptyList()
        return context
            .getSystemService(StorageManager::class.java)
            .storageVolumes
            .filter { it.state == Environment.MEDIA_MOUNTED }
            .mapNotNull { it.directory?.toPath() }
    }

    /** Where GameNative may keep games. Empty while this app may not change them. */
    fun gameRoots(): List<File> =
        if (access() == FileAccess.ALLOWED) volumes().map { it.resolve("GameNative").toFile() } else emptyList()
}
