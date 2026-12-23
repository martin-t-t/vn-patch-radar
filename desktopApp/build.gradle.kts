import org.jetbrains.compose.desktop.application.dsl.TargetFormat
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
            packageName = if (isWindows) "VN Patch Radar" else "vn-patch-radar"
            packageVersion = providers.gradleProperty("app.version").get()
            description = "Finds patches for your visual novels"
            vendor = "VN Patch Radar"
            // Used by the HTTP client and the SQLite driver.
            modules("java.net.http", "java.sql")

            windows {
                iconFile.set(rootProject.file("packaging/windows/icon.ico"))
                perUserInstall = true
                menu = true
                menuGroup = "VN Patch Radar"
                // Never change this: it is how a new version finds and replaces the old one.
                upgradeUuid = "7c0f3c0e-5d0b-4c55-9a53-0d1c6f4e2b8a"
            }
            linux { iconFile.set(file("src/main/resources/icon.png")) }
        }
    }
}
