package io.github.martintt.vnpatchradar.patcher

/** One place of the archive from where files may go into the main folder of the game. Paths use `/`. */
internal class GuestRoot(
    val folder: String,
    val files: List<GuestFile>,
)

/**
 * @property source the path in the archive.
 * @property target the path in the game.
 * @property isDifference whether it changes the file of the game instead of replacing it.
 */
internal class GuestFile(
    val source: String,
    val target: String,
    val isDifference: Boolean,
)

internal sealed interface GuestWork {
    /**
     * @property roots the script takes the first one with a file that the game has too.
     * @property fallback the one for a patch that only adds files, or null when that makes no sense.
     * @property tool the path of xdelta in the archive, when there are differences.
     */
    class Files(
        val roots: List<GuestRoot>,
        val fallback: Int?,
        val tool: String?,
    ) : GuestWork

    class Program(
        val path: String,
    ) : GuestWork
}

/** The game is on one of these. The others are Windows, the downloads, and folders of GameNative. */
internal val GAME_DRIVES = listOf('A') + ('F'..'Y')

/** Enough to recognise a game, without making the script slow. */
private const val MAX_PROBES = 60

/** Copies that GameNative keeps of a program. It may put them back when the game starts. */
private val COPIES = listOf(".original.exe", ".unpacked.exe")

private val String.isProgram get() = endsWith(".exe", ignoreCase = true)

private fun String.windows() = replace('/', '\\')

/**
 * Writes the scripts that change a game from inside its container of GameNative.
 *
 * They only use what the `cmd` of Wine is known to have. It does not always report that a copy failed, so sizes are
 * compared too. Nothing in the game changes before the backup is complete, which `backup.txt` stands for.
 *
 * @param name of the folder with the scripts.
 * @param places where the game may be, without a `\` at the end.
 */
internal class GuestScripts(
    private val work: GuestWork,
    name: String,
    private val places: List<String> = GAME_DRIVES.map { "$it:" },
) {
    /** In the game, so that undoing cannot change another one: each has the same drive in GameNative. */
    private val marker = "vn-patch-radar-$name.txt"

    fun install() =
        script {
            line("title Install a patch")
            line("""if exist "%HERE%installed.txt" goto already""")
            line("""if exist "%HERE%backup.txt" goto interrupted""")
            line("""if exist "%HERE%status.txt" del "%HERE%status.txt"""")
            line("""if exist "%HERE%backup\*" rmdir /s /q "%HERE%backup"""")
            when (work) {
                is GuestWork.Files -> installFiles(work)
                is GuestWork.Program -> installProgram(work)
            }
            line(":already")
            line("echo This patch is installed already.")
            line("goto end")
            line(":interrupted")
            line("echo The last try was interrupted. Run undo.bat first, then this one again.")
            line("goto end")
            line(":nogame")
            line("echo The game was not found. Is this the right game in GameNative?")
            state("no-game")
            line("goto end")
            line(":failed")
            line("echo Something went wrong. Nothing in the game was changed.")
            state("failed")
            line("goto end")
            ending()
        }

    fun undo() =
        script {
            line("title Undo a patch")
            line("""if not exist "%HERE%backup.txt" goto nothing""")
            line("""set /p GAME=<"%HERE%backup.txt"""")
            line("""if not exist "%GAME%\$marker" goto nogame""")
            line("echo Putting the original files back...")
            when (work) {
                is GuestWork.Files -> {
                    work.roots.indices.forEach { line("""if exist "%HERE%root$it.txt" call :restore$it""") }
                }

                is GuestWork.Program -> {
                    line("""cd /d "%HERE%"""")
                    line("""xcopy backup\* "%GAME%\." /e /i /h /r /y /q""")
                    line("if errorlevel 1 set BAD=1")
                }
            }
            line("if defined BAD goto failed")
            line("""for %%m in (installed backup) do if exist "%HERE%%%m.txt" del "%HERE%%%m.txt"""")
            if (work is GuestWork.Files) {
                work.roots.indices.forEach {
                    line("""if exist "%HERE%root$it.txt" del "%HERE%root$it.txt"""")
                }
            }
            line("""del "%GAME%\$marker"""")
            state("undone")
            line("echo Done. The original files are back.")
            line("goto end")
            line(":nothing")
            line("echo This patch is not installed.")
            line("goto end")
            line(":nogame")
            line("echo The game was not found. Is this the right game in GameNative?")
            state("undo-no-game")
            line("goto end")
            line(":failed")
            line("echo Not all files could be put back. Close the game, then run this again.")
            state("undo-failed")
            line("goto end")
            if (work is GuestWork.Files) restoreParts(work)
            ending()
        }

    private fun Lines.installFiles(work: GuestWork.Files) {
        line("echo Looking for the game...")
        work.roots.forEachIndexed { index, _ ->
            places.forEach { line("""if not defined GAME call :probe$index "$it"""") }
        }
        if (work.fallback != null) {
            places.forEach {
                line(
                    """if not defined GAME if exist "$it\*" set "GAME=$it"&set "ROOT=${work.fallback}"&set ONLYADDS=1""",
                )
            }
        }
        line("if not defined GAME goto nogame")
        line("echo The game is in %GAME%\\")
        line("goto root%ROOT%")
        work.roots.forEachIndexed { index, root ->
            line(":root$index")
            line("echo Backing up...")
            targets(root).forEach { line("call :save \"$it\"") }
            line("if defined BAD goto failed")
            line("""echo x>"%HERE%root$index.txt"""")
            mark()
            line("""if not exist "%HERE%backup.txt" goto failed""")
            line("echo Installing. This can take a while...")
            root.files.forEach { file ->
                val part = if (file.isDifference) "change" else "put"
                val source = "%HERE%patch\\${file.source.windows()}"
                line("""call :$part "$source" "${file.target.windows()}"""")
            }
            line("if not defined BAD goto success")
            line("echo It did not work. Putting the original files back...")
            line("set BAD=")
            line("call :restore$index")
            line("if defined BAD goto halfway")
            line("""del "%HERE%backup.txt"""")
            line("""del "%GAME%\$marker"""")
            line("""del "%HERE%root$index.txt"""")
            line("goto failed")
        }
        line(":halfway")
        line("echo Not all files could be put back. Close the game, then run undo.bat.")
        state("undo-failed")
        line("goto end")
        success("""if defined ONLYADDS echo added>"%HERE%status.txt"""")
        work.roots.forEachIndexed { index, root ->
            line(":probe$index")
            probes(root).forEach { probe ->
                line("""if exist "%~1\${probe.windows()}" set "GAME=%~1"&set "ROOT=$index"&exit /b 0""")
            }
            line("exit /b 0")
        }
        restoreParts(work)
        saving()
        putting()
        if (work.tool != null) changing(work.tool)
        comparing()
    }

    private fun Lines.installProgram(work: GuestWork.Program) {
        places.forEach { line("""if not defined GAME if exist "$it\*" set "GAME=$it"""") }
        line("if not defined GAME goto nogame")
        line("echo Backing up the whole game. This can take a while...")
        // The xcopy of Wine splits paths at spaces, also between quotes. The folder of the script has one.
        line("""cd /d "%HERE%"""")
        line("""xcopy "%GAME%\*" backup /e /i /h /y /q""")
        line("if errorlevel 1 goto failed")
        line("""if not exist "%HERE%backup\*" goto failed""")
        mark()
        line("""if not exist "%HERE%backup.txt" goto failed""")
        line("echo.")
        line("echo The program of the patch starts now. If it asks for the folder of the game, it is:")
        line("echo     %GAME%\\")
        line("echo.")
        val folder = work.path.substringBeforeLast('/', "").windows()
        line("""cd /d "%HERE%patch\$folder"""")
        line("""start /wait "" "%HERE%patch\${work.path.windows()}"""")
        line("if errorlevel 1 set BAD=1")
        line("""cd /d "%HERE%"""")
        // Some installers report an error although all went well, so the user has to look.
        success("""if defined BAD echo check>"%HERE%status.txt"""")
    }

    private fun Lines.mark() {
        line("""echo x>"%GAME%\$marker"""")
        line("""if not exist "%GAME%\$marker" goto failed""")
        line("""echo %GAME%>"%HERE%backup.txt"""")
    }

    private fun Lines.success(more: String) {
        line(":success")
        line("""echo x>"%HERE%installed.txt"""")
        state("installed")
        line(more)
        line("echo Done. You can close this window and go back to VNPatcher.")
        line("goto end")
    }

    private fun Lines.saving() {
        line(":save")
        line("if defined BAD exit /b 1")
        line("""if not exist "%GAME%\%~1" exit /b 0""")
        line("""for %%f in ("%HERE%backup\%~1") do if not exist "%%~dpf*" mkdir "%%~dpf" 2>nul""")
        line("""copy /b /y "%GAME%\%~1" "%HERE%backup\%~1" >nul""")
        line("if errorlevel 1 set BAD=1")
        line("""call :compare "%GAME%\%~1" "%HERE%backup\%~1"""")
        line("exit /b 0")
    }

    private fun Lines.putting() {
        line(":put")
        line("if defined BAD exit /b 1")
        line("""for %%f in ("%GAME%\%~2") do if not exist "%%~dpf*" mkdir "%%~dpf" 2>nul""")
        line("""copy /b /y "%~1" "%GAME%\%~2" >nul""")
        line("if errorlevel 1 set BAD=1")
        line("""call :compare "%~1" "%GAME%\%~2"""")
        COPIES.forEach { line("""if /i "%~x2"==".exe" if exist "%GAME%\%~2$it" call :put "%~1" "%~2$it"""") }
        line("exit /b 0")
    }

    private fun Lines.changing(tool: String) {
        line(":change")
        line("if defined BAD exit /b 1")
        // Without quotes, an & in the name would start a command.
        line("""echo   "%~2"""")
        line("""call :build "%HERE%backup\%~2" "%~1"""")
        // GameNative may have changed the program. The patch was made for the original.
        line("""if defined BAD if exist "%HERE%backup\%~2.original.exe" goto original""")
        line("goto built")
        line(":original")
        line("set BAD=")
        line("""call :build "%HERE%backup\%~2.original.exe" "%~1"""")
        line(":built")
        line("if defined BAD echo This version of the file does not fit the patch.")
        line("if defined BAD exit /b 1")
        line("""call :put "%HERE%new.tmp" "%~2"""")
        line("""del "%HERE%new.tmp"""")
        line("exit /b 0")
        line(":build")
        line("""if exist "%HERE%new.tmp" del "%HERE%new.tmp"""")
        line("""if not exist "%~1" set BAD=1&exit /b 1""")
        // It compares checksums, and fails when the file is another version.
        line(""""%HERE%patch\${tool.windows()}" -d -f -s "%~1" "%~2" "%HERE%new.tmp" <nul""")
        line("if errorlevel 1 set BAD=1")
        line("""if not exist "%HERE%new.tmp" set BAD=1""")
        line("exit /b 0")
    }

    private fun Lines.comparing() {
        line(":compare")
        line("set SIZE1=-")
        line("set SIZE2=+")
        line("""for %%f in ("%~1") do set "SIZE1=%%~zf"""")
        line("""for %%f in ("%~2") do set "SIZE2=%%~zf"""")
        line("""if not "%SIZE1%"=="%SIZE2%" set BAD=1""")
        line("exit /b 0")
    }

    private fun Lines.restoreParts(work: GuestWork.Files) {
        work.roots.forEachIndexed { index, root ->
            line(":restore$index")
            targets(root).forEach { line("call :back \"$it\"") }
            line("exit /b 0")
        }
        line(":back")
        line("""if exist "%HERE%backup\%~1" goto copyback""")
        line("""if exist "%GAME%\%~1" del /f /q "%GAME%\%~1"""")
        line("""if exist "%GAME%\%~1" set BAD=1""")
        line("exit /b 0")
        line(":copyback")
        line("""copy /b /y "%HERE%backup\%~1" "%GAME%\%~1" >nul""")
        line("if errorlevel 1 set BAD=1")
        line("exit /b 0")
    }

    /** All files that may change. */
    private fun targets(root: GuestRoot) =
        root.files.flatMap { file ->
            val target = file.target.windows()
            listOf(target) + if (target.isProgram) COPIES.map { target + it } else emptyList()
        }

    /** Differences are useless without their file, so only these count when there are any. */
    private fun probes(root: GuestRoot): List<String> {
        val differences = root.files.filter { it.isDifference }.map { it.target }
        val files = root.files.map { it.target }
        return differences
            .ifEmpty { files.filterNot { it.ending in DOCUMENTS } }
            .take(MAX_PROBES)
    }

    private fun Lines.state(state: String) = line("""echo $state>"%HERE%status.txt"""")

    private fun Lines.ending() {
        line(":end")
        line("echo.")
        line("if not defined VNPR_TEST pause")
        line("exit /b 0")
    }

    private class Lines {
        val text = StringBuilder()

        fun line(line: String) {
            text.append(line).append("\r\n")
        }
    }

    private fun script(content: Lines.() -> Unit): String =
        Lines()
            .apply {
                line("@echo off")
                line("setlocal")
                line("rem Made by VNPatcher. Start it in GameNative, with Open container.")
                line("""set "HERE=%~dp0"""")
                line("set GAME=")
                line("set BAD=")
                line("set ONLYADDS=")
                content()
            }.text
            .toString()
}
