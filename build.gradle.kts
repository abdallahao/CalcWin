import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    kotlin("jvm") version "2.5.0"
    kotlin("plugin.serialization") version "2.5.0"
    id("org.jetbrains.kotlin.plugin.compose") version "2.5.0"
    id("org.jetbrains.compose") version "1.13.0"
}

group = "calces"
version = "0.1.0"

kotlin {
    jvmToolchain(21)
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_21)
    }
}

dependencies {
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)

    // Math / CAS engine and LaTeX rendering (see PRE_BUILD_SPEC.md §1)
    implementation("org.matheclipse:matheclipse-core:3.2.0")
    implementation("org.scilab.forge:jlatexmath:1.0.7")

    // Storage
    implementation("org.xerial:sqlite-jdbc:3.55.0.0")

    // Kotlin runtime helpers
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.11.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.11.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")

    // Symja logs through log4j-api; bridge it to SLF4J so the app has one logging backend.
    implementation("org.apache.logging.log4j:log4j-to-slf4j:2.26.1")
    implementation("org.slf4j:slf4j-simple:2.0.20")

    testImplementation("org.junit.jupiter:junit-jupiter:5.14.5")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher:1.14.5")
}

tasks.test {
    useJUnitPlatform()
    systemProperty("java.awt.headless", "true")
    systemProperty("file.encoding", "UTF-8")
    maxHeapSize = "1536m"
    testLogging {
        events("passed", "failed", "skipped")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}

// Headless runtime smoke check: engine init + evaluation + LaTeX rendering + SQLite history.
// Does not open a window; useful in CI and for verifying the packaged runtime.
tasks.register<JavaExec>("headlessCheck") {
    group = "verification"
    description = "Run engine, LaTeX renderer and SQLite smoke checks in headless mode"
    mainClass.set("calces.MainKt")
    classpath = sourceSets["main"].runtimeClasspath
    args("--headless-check")
    jvmArgs("-Djava.awt.headless=true", "-Dfile.encoding=UTF-8")
}

compose.desktop {
    application {
        mainClass = "calces.MainKt"
        jvmArgs += listOf("-Dfile.encoding=UTF-8")

        nativeDistributions {
            targetFormats(TargetFormat.Msi, TargetFormat.Exe)
            packageName = "CalcWin"
            packageVersion = "1.0.0"
            description = "Clean desktop scientific calculator"
            vendor = "CalcWin"
            modules(
                "java.desktop",
                "java.logging",
                "java.prefs",
                "java.sql",
                "java.naming",
                "java.xml",
                "java.management",
                "jdk.unsupported",
            )
            windows {
                menu = true
                shortcut = true
                dirChooser = true
                perUserInstall = true
            }
        }
    }
}
