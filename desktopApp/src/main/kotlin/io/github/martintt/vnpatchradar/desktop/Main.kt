package io.github.martintt.vnpatchradar.desktop

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.annotation.ExperimentalCoilApi
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.network.ktor3.KtorNetworkFetcherFactory
import io.github.martintt.vnpatchradar.core.GameDetector
import io.github.martintt.vnpatchradar.core.artwork.ArtworkFinder
import io.github.martintt.vnpatchradar.core.artwork.SteamArtwork
import io.github.martintt.vnpatchradar.core.db.PatchRadarDatabase
import io.github.martintt.vnpatchradar.core.download.DownloadClient
import io.github.martintt.vnpatchradar.core.identify.VisualNovelIdentifier
import io.github.martintt.vnpatchradar.core.match.DatabaseMatchStore
import io.github.martintt.vnpatchradar.core.settings.DatabaseSettingsStore
import io.github.martintt.vnpatchradar.core.settings.vndbLanguage
import io.github.martintt.vnpatchradar.core.vndb.VndbClient
import io.github.martintt.vnpatchradar.core.vndb.VndbPatchSource
import io.github.martintt.vnpatchradar.desktop.steam.ProtonPrograms
import io.github.martintt.vnpatchradar.desktop.steam.SteamGameDetector
import io.github.martintt.vnpatchradar.patcher.PatchInstaller
import io.github.martintt.vnpatchradar.patching.Installation
import io.github.martintt.vnpatchradar.patching.LocalPatching
import io.github.martintt.vnpatchradar.patching.ReleaseUpdater
import io.github.martintt.vnpatchradar.ui.APP_NAME
import io.github.martintt.vnpatchradar.ui.App
import io.github.martintt.vnpatchradar.ui.AppFont
import io.github.martintt.vnpatchradar.ui.AppModel
import io.github.martintt.vnpatchradar.ui.Opening
import io.ktor.client.HttpClient
import io.ktor.client.engine.java.Java
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import okio.Path.Companion.toOkioPath
import org.jetbrains.skia.Image
import java.awt.Dimension
import java.nio.file.Path
import java.util.Locale
import java.util.Properties
import kotlin.io.path.createDirectories
import kotlin.io.path.createTempDirectory

/** Native resolution of the Steam Deck screen. */
internal val STEAM_DECK_SIZE = DpSize(1280.dp, 800.dp)

private val MINIMUM_SIZE = Dimension(1024, 640)

/** Installs the file after it as an update, the way the app itself does. Used to test the packages. */
private const val INSTALL_UPDATE = "--install-update"

fun main(arguments: Array<String>) {
    val isRehearsal = arguments.firstOrNull() == REHEARSE
    val folder = if (isRehearsal) createTempDirectory("vnpatcher") else dataFolder().createDirectories()
    val installation = installation(folder)
    if (arguments.firstOrNull() == INSTALL_UPDATE) {
        installUpdate(Path.of(arguments[1]), checkNotNull(installation) { "Only the packaged app can update itself" })
        return
    }

    val shouldClose = MutableStateFlow(false)
    val model =
        createModel(folder, installation, if (isRehearsal) rehearsalGames else SteamGameDetector()) {
            shouldClose.value = true
        }
    setUpCovers(folder)
    model.patching?.start()
    model.scan()
    if (!isRehearsal) model.updates?.check()
    // Steam sets this on the Deck, where it maps the controller to keys.
    val isSteamDeck = System.getenv("SteamDeck") == "1"

    val icon = readIcon()
    AppFont.family =
        FontFamily(
            readFont("medium", FontWeight.Normal),
            readFont("semibold", FontWeight.SemiBold),
            readFont("bold", FontWeight.Bold),
            readFont("extrabold", FontWeight.ExtraBold),
        )
    application {
        var isVisible by remember { mutableStateOf(true) }
        LaunchedEffect(Unit) {
            shouldClose.first { it }
            // Stopping takes a moment, and a window that stays looks as if it ignored the click. While files are being
            // changed it does stay, because the app cannot stop yet.
            if (!model.state.value.isChangingFiles) isVisible = false
            model.patching?.finish()
            exitApplication()
        }
        if (isRehearsal) {
            LaunchedEffect(Unit) {
                rehearse(model)
                shouldClose.value = true
            }
        }
        Window(
            onCloseRequest = { shouldClose.value = true },
            state = rememberWindowState(size = STEAM_DECK_SIZE),
            visible = isVisible,
            title = APP_NAME,
            icon = icon,
        ) {
            window.minimumSize = MINIMUM_SIZE
            Opening(model) { App(model, keysAreController = isSteamDeck, canPlay = true) }
        }
    }
}

private fun readIcon(): Painter {
    val image = Image.makeFromEncoded(readResource("/icon.png"))
    return BitmapPainter(image.toComposeImageBitmap())
}

private fun readFont(
    name: String,
    weight: FontWeight,
) = Font("figtree-$name", readResource("/font/figtree_$name.ttf"), weight)

private fun readResource(path: String) =
    checkNotNull(SteamGameDetector::class.java.getResourceAsStream(path)).use { it.readBytes() }

private fun createModel(
    folder: Path,
    installation: Installation?,
    detector: GameDetector,
    close: () -> Unit,
): AppModel {
    val driver = JdbcSqliteDriver("jdbc:sqlite:${folder.resolve("data.db")}", Properties(), PatchRadarDatabase.Schema)
    val database = PatchRadarDatabase(driver)
    val vndb = VndbClient(Java.create())
    val locale = Locale.getDefault()
    return AppModel(
        detector = detector,
        identify = VisualNovelIdentifier(vndb, database, dispatcher = Dispatchers.IO)::identify,
        searchVisualNovels = vndb::searchVisualNovels,
        matchStore = DatabaseMatchStore(database),
        patchSource = VndbPatchSource(vndb, database, dispatcher = Dispatchers.IO),
        settingsStore = DatabaseSettingsStore(database, vndbLanguage(locale.language, locale.country)),
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main),
        artwork = ArtworkFinder(SteamArtwork(Java.create()), vndb),
        patchingService =
            LocalPatching(
                PatchInstaller(folder.resolve("installs")),
                DownloadClient(Java.create(), programs = true),
                ::downloadFolder,
                ::storagePlaces,
                if (IS_WINDOWS) WindowsPrograms else ProtonPrograms(),
            ),
        updater =
            System.getProperty("jpackage.app-version")?.let { version ->
                installation?.let { ReleaseUpdater(version, it, DownloadClient(Java.create()), close) }
            },
    )
}

@OptIn(ExperimentalCoilApi::class)
private fun setUpCovers(folder: Path) =
    SingletonImageLoader.setSafe { context ->
        ImageLoader
            .Builder(context)
            .components { add(KtorNetworkFetcherFactory(HttpClient(Java))) }
            // Enough for the large pictures of about 15 games. They are not on the heap of Java.
            .memoryCache { MemoryCache.Builder().maxSizeBytes(200L * 1024 * 1024).build() }
            .diskCache {
                DiskCache
                    .Builder()
                    .directory(folder.resolve("covers").toOkioPath())
                    .maxSizeBytes(100L * 1024 * 1024)
                    .build()
            }.build()
    }
