package io.github.martintt.vnpatchradar.patcher

import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

class LayoutSuggestionTest {
    private val temp = Files.createTempDirectory("suggestion")
    private val game = Files.createDirectory(temp.resolve("game"))
    private val installer = PatchInstaller(temp.resolve("storage"))

    init {
        listOf("game.exe", "Data/Script.xp3", "Data/voice.xp3", "Data/fr/note.txt", "old/Script.xp3", "readme.txt")
            .forEach { game.put(it, "") }
        repeat(30) { game.put("many/$it/index.txt", "") }
    }

    @AfterTest
    fun clean() {
        temp.toFile().deleteRecursively()
    }

    @Test
    fun keepsAPatchThatLooksLikeTheGame() {
        assertEquals(Layout() to true, suggest("data/script.xp3", "readme-fr.txt"))
        assertEquals(Layout() to true, suggest("data/new.xp3", "patch.exe"))
    }

    @Test
    fun leavesOutFoldersAroundThePatch() {
        assertEquals(Layout("My patch/files") to true, suggest("My patch/files/data/voice.xp3", "My patch/files/x.xp3"))
        assertEquals(Layout("My patch") to true, suggest("My patch/data/new.xp3", "My patch/a.txt"))
        assertEquals(Layout("My patch") to false, suggest("My patch/patch.xp3", "My patch/a.txt"))
    }

    @Test
    fun findsTheFolderInTheGame() {
        assertEquals(Layout("", "Data") to true, suggest("voice.xp3", "new.xp3", "font.ttf"))
        assertEquals(Layout("fr", "Data") to true, suggest("fr/voice.xp3", "fr/script.xp3"))
    }

    @Test
    fun asksWhenItIsNotClear() {
        // It is in two folders of the game.
        assertEquals(false, suggest("script.xp3").second)
        // Most of the patch would be left out.
        assertEquals(false, suggest("a/data/voice.xp3", "b/1", "b/2", "b/3").second)
        assertEquals(Layout() to false, suggest("patch.xp3"))
        assertEquals(Layout() to false, suggest("index.txt"))
    }

    @Test
    fun listsTheFoldersToChooseFrom() {
        val archive = zip(temp.resolve("patch.zip"), "b/c/1.txt" to "", "a/2.txt" to "", "3.txt" to "")
        val suggestion = runBlocking { installer.suggest(archive, game) }
        assertEquals(listOf("a", "b", "b/c"), suggestion.archiveFolders)
        assertEquals(listOf("Data", "Data/fr", "many"), suggestion.gameFolders.take(3))
    }

    private fun suggest(vararg names: String): Pair<Layout, Boolean> {
        val archive = zip(temp.resolve("patch.zip"), *names.map { it to "" }.toTypedArray())
        return runBlocking { installer.suggest(archive, game) }.let { it.layout to it.isCertain }
    }
}
