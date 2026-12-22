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
}

compose.desktop {
    application {
        mainClass = "io.github.martintt.vnpatchradar.desktop.MainKt"
        nativeDistributions {
            packageName = "vn-patch-radar"
            packageVersion = "1.0.0"
            // Used by the HTTP client and the SQLite driver.
            modules("java.net.http", "java.sql")
        }
    }
}
