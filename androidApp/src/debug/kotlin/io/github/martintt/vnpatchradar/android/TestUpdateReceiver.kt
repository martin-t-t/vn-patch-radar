package io.github.martintt.vnpatchradar.android

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Installs the update that the test has put in the place of a download. */
class TestUpdateReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        CoroutineScope(Dispatchers.Main).launch {
            try {
                ApkInstallation(context.applicationContext).restartWhenClosed()
            } catch (e: Exception) {
                Log.e("TestUpdate", "The update failed", e)
            }
        }
    }
}
