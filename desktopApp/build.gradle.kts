import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.compose.desktop.application.tasks.AbstractJPackageTask
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.compose.compiler)
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

dependencies {
    implementation(projects.core)
    implementation(projects.patching)
    implementation(projects.ui)
    implementation(compose.desktop.currentOs)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.ktor)
    implementation(libs.jna.platform)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.coroutines.swing)
    implementation(libs.ktor.client.java)
    implementation(libs.sqldelight.sqlite.driver)
    runtimeOnly(libs.slf4j.nop)
    testImplementation(libs.kotlin.test.junit)
    testImplementation(libs.ktor.client.mock)
}

val isWindows = System.getProperty("os.name").startsWith("Windows")

compose.desktop {
    application {
        mainClass = "io.github.martintt.vnpatchradar.desktop.MainKt"
        nativeDistributions {
            targetFormats(TargetFormat.Msi)
            // On Windows this names the installation folder, which must differ from the data folder in
            // DataFolder.kt. Both are in %LOCALAPPDATA%, and uninstalling removes the former.
            packageName = if (isWindows) "VNPatcher" else "vnpatcher"
            packageVersion = providers.gradleProperty("app.version").get()
            description = "Finds patches for your visual novels"
            vendor = "VNPatcher"
            // Used by the HTTP client and the SQLite driver.
            modules("java.net.http", "java.sql")

            windows {
                iconFile.set(rootProject.file("packaging/windows/icon.ico"))
                perUserInstall = true
                menu = true
                menuGroup = "VNPatcher"
                // Never change this: it is how a new version finds and replaces the old one.
                upgradeUuid = "7c0f3c0e-5d0b-4c55-9a53-0d1c6f4e2b8a"
            }
            linux { iconFile.set(file("src/main/resources/icon.png")) }
        }
    }
}

/**
 * Lets the packaged app run once, and keeps what Java loaded for that in an archive. With it, the app opens faster and
 * without freezing. Java ignores the archive when a file of the app has another size or time than now.
 */
abstract class RehearseStart : DefaultTask() {
    @get:Internal
    abstract val image: DirectoryProperty

    @get:Inject
    abstract val processes: ExecOperations

    @TaskAction
    fun run() {
        val root = image.get().asFile
        val launcher = listOf("VNPatcher.exe", "bin/vnpatcher").map(root::resolve).first { it.exists() }
        val app = listOf("app", "lib/app").map(root::resolve).first { it.isDirectory }
        // The Windows installer only keeps even seconds.
        app.listFiles().orEmpty().filter { it.extension == "jar" }.forEach {
            it.setLastModified(it.lastModified() / 2000 * 2000)
        }
        val archive = app.resolve("classes.jsa")
        archive.delete()
        val option = "java-options=-XX:SharedArchiveFile=\$APPDIR${File.separator}${archive.name}"
        val config = app.listFiles().orEmpty().single { it.extension == "cfg" }
        // The option is there already when this ran before.
        val lines = config.readLines() - option
        config.writeText(lines.joinToString("\n", postfix = "\n"))
        // The archive builds on one of Java itself, which the runtime of the app does not come with.
        launch(launcher, "-Xshare:dump")
        launch(launcher, "-XX:ArchiveClassesAtExit=\"${archive.path}\"")
        check(archive.exists()) { "Java did not write ${archive.path}" }
        // Java makes them read-only, which gets in the way of building again.
        root.walk().filter { it.extension == "jsa" }.forEach { it.setWritable(true) }
        config.writeText((lines + option).joinToString("\n", postfix = "\n"))
    }

    private fun launch(
        launcher: File,
        option: String,
    ) = processes.exec {
        commandLine(launcher.path, "--rehearse")
        environment("JAVA_TOOL_OPTIONS", option)
    }
}

val packagedApp = layout.buildDirectory.dir("compose/binaries/main/app/${if (isWindows) "VNPatcher" else "vnpatcher"}")

val rehearseStart =
    tasks.register<RehearseStart>("rehearseStart") {
        dependsOn("createDistributable")
        image = packagedApp
    }

// The installer has to contain the archive too.
tasks.withType<AbstractJPackageTask>().matching { it.name == "packageMsi" }.configureEach {
    dependsOn(rehearseStart)
    appImage = packagedApp
}
