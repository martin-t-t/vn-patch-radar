package io.github.martintt.vnpatchradar.core

/** Finds the games installed on the current device. Implementations never modify launcher files. */
fun interface GameDetector {
    suspend fun detectInstalledGames(): List<InstalledGame>
}
