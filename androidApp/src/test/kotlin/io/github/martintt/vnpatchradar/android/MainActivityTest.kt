package io.github.martintt.vnpatchradar.android

import androidx.activity.ComponentActivity
import kotlin.test.Test
import kotlin.test.assertTrue

class MainActivityTest {
    @Test
    fun hostsComposeContent() {
        assertTrue(ComponentActivity::class.java.isAssignableFrom(MainActivity::class.java))
    }
}
