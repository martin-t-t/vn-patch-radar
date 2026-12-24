package io.github.martintt.vnpatchradar.android

import android.app.Application
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import app.cash.sqldelight.driver.android.AndroidSqliteDriver
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.annotation.ExperimentalCoilApi
import coil3.network.ktor3.KtorNetworkFetcherFactory
import io.github.martintt.vnpatchradar.core.artwork.ArtworkFinder
import io.github.martintt.vnpatchradar.core.artwork.SteamArtwork
import io.github.martintt.vnpatchradar.core.db.PatchRadarDatabase
import io.github.martintt.vnpatchradar.core.download.DownloadClient
import io.github.martintt.vnpatchradar.core.gamenative.GameNativeDetector
import io.github.martintt.vnpatchradar.core.identify.VisualNovelIdentifier
import io.github.martintt.vnpatchradar.core.match.DatabaseMatchStore
import io.github.martintt.vnpatchradar.core.settings.DatabaseSettingsStore
import io.github.martintt.vnpatchradar.core.settings.vndbLanguage
import io.github.martintt.vnpatchradar.core.vndb.VndbClient
import io.github.martintt.vnpatchradar.core.vndb.VndbPatchSource
import io.github.martintt.vnpatchradar.patcher.GuestPatches
import io.github.martintt.vnpatchradar.patcher.PatchInstaller
import io.github.martintt.vnpatchradar.patching.GameNativeFolders
import io.github.martintt.vnpatchradar.patching.LocalPatching
import io.github.martintt.vnpatchradar.patching.ReleaseUpdater
import io.github.martintt.vnpatchradar.ui.AppFont
import io.github.martintt.vnpatchradar.ui.AppModel
import io.github.martintt.vnpatchradar.ui.AppUpdater
import io.github.martintt.vnpatchradar.ui.FileAccess
import io.ktor.client.HttpClient
import io.ktor.client.engine.android.Android
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.util.Locale

/** Holds the model, so that it outlives the activity when the screen changes. */
open class PatchRadarApplication : Application() {
    val folder by lazy { SharedFolder(this) }
    internal val storage by lazy { DeviceStorage(this) }

    open val model: AppModel by lazy {
        val database = PatchRadarDatabase(AndroidSqliteDriver(PatchRadarDatabase.Schema, this, "data.db"))
        val vndb = VndbClient(Android.create())
        val locale = Locale.getDefault()
        AppModel(
            detector = GameNativeDetector(folder, GameNativeFolders { storage.gameRoots() }),
            identify = VisualNovelIdentifier(vndb, database, dispatcher = Dispatchers.IO)::identify,
            searchVisualNovels = vndb::searchVisualNovels,
            matchStore = DatabaseMatchStore(database),
            patchSource = VndbPatchSource(vndb, database, dispatcher = Dispatchers.IO),
            settingsStore = DatabaseSettingsStore(database, vndbLanguage(locale.language, locale.country)),
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Main),
            artwork = ArtworkFinder(SteamArtwork(Android.create()), vndb),
            patchingService =
                LocalPatching(
                    PatchInstaller(filesDir.toPath().resolve("installs")),
                    DownloadClient(Android.create()),
                    storage::downloads,
                    storage::volumes,
                    guests = GuestPatches { storage.downloads().resolve(LocalPatching.GUESTS) },
                    guestsAllowed = { storage.access() == FileAccess.ALLOWED },
                ),
            updater = if (isTestBuild) null else updater(),
        )
    }

    private fun updater(): AppUpdater {
        val version = packageManager.getPackageInfo(packageName, 0).versionName.orEmpty()
        val releases = ReleaseUpdater(version, ApkInstallation(this), DownloadClient(Android.create())) {}
        return object : AppUpdater by releases {
            // Android does not let an app open itself.
            override val opensAgain = false
        }
    }

    @OptIn(ExperimentalCoilApi::class)
    override fun onCreate() {
        super.onCreate()
        AppFont.family =
            FontFamily(
                Font(R.font.figtree_medium, FontWeight.Normal),
                Font(R.font.figtree_semibold, FontWeight.SemiBold),
                Font(R.font.figtree_bold, FontWeight.Bold),
                Font(R.font.figtree_extrabold, FontWeight.ExtraBold),
            )
        model.patching?.start()
        model.updates?.check()
        SingletonImageLoader.setSafe { context ->
            ImageLoader.Builder(context).components { add(KtorNetworkFetcherFactory(HttpClient(Android))) }.build()
        }
    }
}
