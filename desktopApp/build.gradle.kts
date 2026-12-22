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
    implementation(libs.jna.platform)
    implementation(libs.kotlinx.coroutines.core)
    testImplementation(libs.kotlin.test.junit)
}

compose.desktop {
    application {
        mainClass = "io.github.martintt.vnpatchradar.desktop.MainKt"
        nativeDistributions {
            packageName = "vn-patch-radar"
            packageVersion = "1.0.0"
        }
    }
}
