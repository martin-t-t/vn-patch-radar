package io.github.martintt.vnpatchradar.android

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInstaller
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import io.github.martintt.vnpatchradar.patching.Installation
import io.github.martintt.vnpatchradar.ui.UpdateRefused
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.IOException
import java.nio.file.Path
import kotlin.time.Duration.Companion.seconds

private val BACK_ON_SCREEN = 1.seconds

/**
 * Lets Android put a new version over this one. That only works when both are signed with the same key. Android
 * asks once to allow updates from this app. Before Android 12 it also asks each time, and later only at times. It closes
 * the app when it goes on.
 */
internal class ApkInstallation(
    private val context: Context,
) : Installation {
    override val suffix = "-android.apk"
    override val download: Path = context.cacheDir.toPath().resolve("updates/update.apk")

    override fun prepare() = Unit

    override suspend fun restartWhenClosed() {
        val packages = context.packageManager
        val wasAllowed = packages.canRequestPackageInstalls()
        try {
            install()
        } catch (e: UpdateRefused) {
            // Android gives up on the update when the user has just allowed this app to install it.
            if (wasAllowed || !packages.canRequestPackageInstalls()) throw e
            // Only an app on the screen may ask, and this one is just coming back.
            delay(BACK_ON_SCREEN)
            install()
        }
    }

    private suspend fun install() {
        val answers = Channel<Intent>(Channel.UNLIMITED)
        val receiver =
            object : BroadcastReceiver() {
                override fun onReceive(
                    context: Context,
                    intent: Intent,
                ) {
                    answers.trySend(intent)
                }
            }
        val installer = context.packageManager.packageInstaller
        val id = withContext(Dispatchers.IO) { installer.createSession(parameters()) }
        val action = "${context.packageName}.UPDATE_$id"
        ContextCompat.registerReceiver(
            context,
            receiver,
            IntentFilter(action),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        try {
            withContext(Dispatchers.IO) { commit(installer, id, action) }
            follow(answers)
        } finally {
            context.unregisterReceiver(receiver)
            try {
                installer.abandonSession(id)
            } catch (_: SecurityException) {
                // It has ended.
            }
        }
    }

    private fun parameters() =
        PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setSize(download.toFile().length())
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
        }

    private fun commit(
        installer: PackageInstaller,
        id: Int,
        action: String,
    ) = installer.openSession(id).use { session ->
        val file = download.toFile()
        session.openWrite("app", 0, file.length()).use { output ->
            file.inputStream().use { it.copyTo(output) }
            session.fsync(output)
        }
        // Android adds its answer to the intent.
        val mutable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
        val answer =
            PendingIntent.getBroadcast(
                context,
                id,
                Intent(action).setPackage(context.packageName),
                PendingIntent.FLAG_UPDATE_CURRENT or mutable,
            )
        session.commit(answer.intentSender)
    }

    private suspend fun follow(answers: Channel<Intent>) {
        for (answer in answers) {
            when (answer.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
                PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                    val question =
                        IntentCompat.getParcelableExtra(answer, Intent.EXTRA_INTENT, Intent::class.java)
                            ?: throw IOException("Android did not say what to ask")
                    context.startActivity(question.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }

                PackageInstaller.STATUS_SUCCESS -> {
                    return
                }

                PackageInstaller.STATUS_FAILURE_ABORTED -> {
                    throw UpdateRefused()
                }

                else -> {
                    throw IOException(answer.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE))
                }
            }
        }
    }
}

/** A test build is signed with another key, so a release cannot replace it. */
internal val Context.isTestBuild get() = applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
