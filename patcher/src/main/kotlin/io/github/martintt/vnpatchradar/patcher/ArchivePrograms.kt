package io.github.martintt.vnpatchradar.patcher

/** What changes files instead of replacing them. Without the program that reads them, they do nothing. */
internal val DIFFERENCES = setOf("xdelta", "xdelta3", "vcdiff", "bsdiff", "hdiff")

/** Tools that the real program uses. */
private val TOOL = Regex("""(xdelta|bspatch|hpatch|7z|unrar|ffmpeg|vc_?redist|unins).*""", RegexOption.IGNORE_CASE)
private val INSTALLER = Regex(""".*(setup|install|patcher|patcheur).*""", RegexOption.IGNORE_CASE)
private val LINUX_ENDINGS = setOf("", "sh", "appimage", "x86_64")
internal val DOCUMENTS = setOf("txt", "md", "pdf", "url", "htm", "html", "rtf", "nfo", "jpg", "png")

internal val String.ending get() = substringAfterLast('.', "").lowercase()

/**
 * Finds out whether the patch has to be installed by a program in the archive, rather than by copying its files.
 *
 * @param fits whether the other files clearly belong into the game.
 * @param gameNames the files in the main folder of the game, in lower case. A patch may replace its programs.
 * @return the paths of the programs, the best one first, or null when the files are to be copied.
 */
internal fun programsNeeded(
    patch: List<String>,
    gameNames: Set<String>,
    fits: Boolean,
): List<String>? {
    val paths = patch.map { it.replace('\\', '/') }
    val programs = programsIn(paths, gameNames)
    if (paths.any { it.ending in DIFFERENCES }) return programs
    val installers = programs.filter { INSTALLER.matches(it.substringAfterLast('/')) }
    if (installers.isEmpty()) return null
    val onlyInstallers = paths.all { it in installers || it.ending in DOCUMENTS }
    return installers.takeIf { onlyInstallers || !fits }
}

private fun programsIn(
    paths: List<String>,
    gameNames: Set<String>,
): List<String> {
    val programs =
        paths.filter { path ->
            val name = path.substringAfterLast('/')
            val isLinux = name.contains("linux", ignoreCase = true) && name.ending in LINUX_ENDINGS
            (name.ending == "exe" || isLinux) && !TOOL.matches(name) && name.lowercase() !in gameNames
        }
    // Those further down are mostly helpers.
    val depth = programs.minOfOrNull { path -> path.count { it == '/' } }
    return programs
        .filter { path -> path.count { it == '/' } == depth }
        .sortedByDescending { INSTALLER.matches(it.substringAfterLast('/')) }
}
