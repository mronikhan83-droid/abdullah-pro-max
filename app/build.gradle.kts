// v1.5.1 build fix: in a Gradle Kotlin DSL script, fully-qualified java.*
// references do NOT resolve — `java` in script scope is the Java plugin
// extension, so `java.util` / `java.awt` / `java.io` / `javax.imageio` fail
// with "Unresolved reference" (13 errors, Run #13). These explicit imports
// must stay at the top, before the plugins block, and the task below uses
// the simple names (Base64, File).
import java.util.Base64
import java.io.File
import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// v1.5.0: the launcher icon is generated at build time from the Base64 logo
// already embedded in data/LogoData.kt. The GitHub snapshot push carries UTF-8
// text only, so no binary mipmap PNG can be pushed — instead this task decodes
// the 384x384 logo PNG and writes it into the standard launcher densities
// under build/generated/launcher-icon/res. The logo is a white ring +
// "JDH FASHION" wordmark on black, the ring nearly touching the frame edges,
// so it survives both the square and the round launcher masks unchanged —
// the same PNG is used for both icons.
//
// The icon-generation logic itself (Base64 decode, write the 384x384 PNG
// bytes into mdpi/hdpi/xhdpi/xxhdpi/xxxhdpi as ic_launcher.png +
// ic_launcher_round.png) is unchanged. No downscaling is done (Android
// scales mipmap bitmaps at runtime) and no AWT/ImageIO is used — the earlier
// AWT downscale version kept failing on the headless CI runner, so the task
// is plain java.util.Base64 + java.io only; no new dependencies or plugins.
//
// v1.5.1 third build fix (Run #16, WorkValidationException on
// extractDeepLinksDebug): the generated res dir MUST be registered through
// AGP's Variant API (com.android.build.api.variant.SourceDirectories
// .addGeneratedSourceDirectory, available since AGP 7.0; this project uses
// AGP 8.7.3 / Gradle 8.9), NOT through sourceSets.res.srcDir plus manual
// dependsOn edges. Gradle 8.9 implicit-dependency validation flags EVERY
// task that consumes the dir — generate*Resources and map*SourceSetPaths
// were fixed with explicit edges (Run #14), then extractDeepLinksDebug
// failed the same way (Run #16), and more consumers (process*Resources,
// etc.) would follow one by one. With addGeneratedSourceDirectory, AGP
// itself wires the task dependency into every current and future consumer,
// so no manual edges are needed — the old narrow dependsOn blocks and the
// res.srcDir registration are removed. The task is a proper DefaultTask
// subclass with an @OutputDirectory property, which is what the Variant API
// requires (wired via the GenerateLauncherIconTask::outputDir reference).
abstract class GenerateLauncherIconTask : DefaultTask() {

    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val logoFile: RegularFileProperty

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun generate() {
        val text = logoFile.get().asFile.readText()
        val partsBlock = Regex("PARTS\\s*=\\s*arrayOf\\((.*?)\\)", RegexOption.DOT_MATCHES_ALL)
            .find(text)?.groupValues?.get(1)
            ?: error("LogoData PARTS array not found in LogoData.kt")
        val base64 = Regex("\"([^\"]+)\"").findAll(partsBlock).joinToString("") { it.groupValues[1] }
        val bytes = Base64.getDecoder().decode(base64)
        val outRoot = outputDir.get().asFile
        for (density in listOf("mdpi", "hdpi", "xhdpi", "xxhdpi", "xxxhdpi")) {
            val dir = File(outRoot, "mipmap-$density").apply { mkdirs() }
            File(dir, "ic_launcher.png").writeBytes(bytes)
            File(dir, "ic_launcher_round.png").writeBytes(bytes)
        }
    }
}

val generateLauncherIcon = tasks.register<GenerateLauncherIconTask>("generateLauncherIcon") {
    logoFile.set(layout.projectDirectory.file("src/main/java/com/replypilot/ai/data/LogoData.kt"))
    outputDir.set(layout.buildDirectory.dir("generated/launcher-icon/res"))
}

android {
    namespace = "com.replypilot.ai"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.replypilot.ai"
        minSdk = 26
        targetSdk = 35
        versionCode = 10
        versionName = "1.5.1"
    }
    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    packaging { resources.excludes += "/META-INF/{AL2.0,LGPL2.1}" }
}

// Register the generated icon dir with AGP's Variant API (see the comment
// above the task). AGP wires the task dependency into every consumer
// (generate*Resources, map*SourceSetPaths, extractDeepLinks*, merge*,
// process*, ...) automatically — no manual res.srcDir, no dependsOn edges.
androidComponents {
    onVariants { variant ->
        variant.sources.res?.addGeneratedSourceDirectory(
            generateLauncherIcon,
            GenerateLauncherIconTask::outputDir
        )
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.activity:activity-compose:1.10.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.datastore:datastore-preferences:1.1.1")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0")
    debugImplementation("androidx.compose.ui:ui-tooling")
}
