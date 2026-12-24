package io.github.martintt.vnpatchradar.android

import android.content.ActivityNotFoundException
import android.graphics.Color
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.addCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import io.github.martintt.vnpatchradar.ui.App
import io.github.martintt.vnpatchradar.ui.FileAccess
import io.github.martintt.vnpatchradar.ui.GameNativeSetup
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val app get() = application as PatchRadarApplication

    internal val secondDisplay by lazy { SecondDisplay(this, app.model, ::gameNativeSetup) }

    private val gameNative by lazy {
        GAME_NATIVE.firstNotNullOfOrNull { packageManager.getLaunchIntentForPackage(it) }
    }

    private var fileAccess by mutableStateOf(FileAccess.UNSUPPORTED)

    private val folderPicker =
        registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { folder ->
            if (folder != null) {
                app.folder.choose(folder)
                app.model.scan(restart = true)
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The app is always dark, also when the system is not.
        val bars = SystemBarStyle.dark(Color.TRANSPARENT)
        enableEdgeToEdge(bars, bars)
        onBackPressedDispatcher.addCallback(this) { if (!app.model.back()) finish() }
        setContent { App(app.model, gameNative = gameNativeSetup(), secondScreen = secondDisplay.state) }
        lifecycleScope.launch { stayAwakeWhilePatching() }
        lifecycleScope.launch { repeatOnLifecycle(Lifecycle.State.STARTED) { secondDisplay.run() } }
    }

    private fun gameNativeSetup() =
        GameNativeSetup(
            chooseFolder = ::chooseFolder,
            openGameNative = gameNative?.let { intent -> { startActivity(intent) } },
            fileAccess = fileAccess,
            allowFileAccess = ::allowFileAccess,
        )

    /** Games may have been installed in GameNative in the meantime, or access to files allowed. */
    override fun onStart() {
        super.onStart()
        val before = fileAccess
        fileAccess = app.storage.access()
        app.model.scan(restart = fileAccess != before)
    }

    /** Android would stop the app soon after the screen turns off. */
    private suspend fun stayAwakeWhilePatching() =
        app.model.state.map { it.isChangingFiles }.distinctUntilChanged().collect { busy ->
            if (busy) {
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            } else {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }

    private fun allowFileAccess() {
        try {
            startActivity(app.storage.accessSettings())
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, R.string.no_file_access_setting, Toast.LENGTH_LONG).show()
        }
    }

    private fun chooseFolder() {
        try {
            folderPicker.launch(null)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, R.string.no_folder_picker, Toast.LENGTH_LONG).show()
        }
    }
}
