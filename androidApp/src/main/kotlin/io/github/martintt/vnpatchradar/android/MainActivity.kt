package io.github.martintt.vnpatchradar.android

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import io.github.martintt.vnpatchradar.ui.App

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val model = (application as PatchRadarApplication).model
        onBackPressedDispatcher.addCallback(this) { if (!model.back()) finish() }
        setContent { App(model) }
    }
}
