package io.github.martintt.vnpatchradar.android

import android.content.ActivityNotFoundException
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import io.github.martintt.vnpatchradar.ui.App
import io.github.martintt.vnpatchradar.ui.GameNativeSetup
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val app get() = application as PatchRadarApplication

    internal val secondDisplay by lazy { SecondDisplay(this, app.model) }

    private val folderPicker =
        registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { folder ->
            if (folder != null) {
                app.folder.choose(folder)
                app.model.scan(restart = true)
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        onBackPressedDispatcher.addCallback(this) { if (!app.model.back()) finish() }
        val gameNative = GAME_NATIVE.firstNotNullOfOrNull { packageManager.getLaunchIntentForPackage(it) }
        val setup =
            GameNativeSetup(
                chooseFolder = ::chooseFolder,
                openGameNative = gameNative?.let { intent -> { startActivity(intent) } },
            )
        setContent { App(app.model, gameNative = setup, secondScreen = secondDisplay.state) }
        lifecycleScope.launch { repeatOnLifecycle(Lifecycle.State.STARTED) { secondDisplay.run() } }
    }

    /** Games may have been installed in GameNative in the meantime. */
    override fun onStart() {
        super.onStart()
        app.model.scan()
    }

    private fun chooseFolder() {
        try {
            folderPicker.launch(null)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, R.string.no_folder_picker, Toast.LENGTH_LONG).show()
        }
    }

    private companion object {
        /** GameNative and its Gold edition. Also listed in the manifest. */
        val GAME_NATIVE = listOf("app.gamenative", "app.gamenative.gold")
    }
}
