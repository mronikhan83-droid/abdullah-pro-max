plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// v1.5.0: the launcher icon is generated at build time from the Base64 logo
// already embedded in data/LogoData.kt. The GitHub snapshot push carries UTF-8
// text only, so no binary mipmap PNG can be pushed — instead this task decodes
// the 384x384 logo PNG and downscales it into the standard launcher densities
// under build/generated/launcher-icon/res, which is registered as an extra res
// source dir below. The logo is a white ring + "JDH FASHION" wordmark on black,
// the ring nearly touching the frame edges, so it survives both the square and
// the round launcher masks unchanged — the same PNG is used for both icons.
// Only JDK/Gradle built-ins are used (java.util.Base64, javax.imageio).
val launcherIconDir = layout.buildDirectory.dir("generated/launcher-icon/res")

tasks.register("generateLauncherIcon") {
    val logoFile = file("src/main/java/com/replypilot/ai/data/LogoData.kt")
    inputs.file(logoFile)
    outputs.dir(launcherIconDir)
    doLast {
        System.setProperty("java.awt.headless", "true")
        val text = logoFile.readText()
        val partsBlock = Regex("PARTS\\s*=\\s*arrayOf\\((.*?)\\)", RegexOption.DOT_MATCHES_ALL)
            .find(text)?.groupValues?.get(1)
            ?: error("LogoData PARTS array not found in LogoData.kt")
        val base64 = Regex("\"([^\"]+)\"").findAll(partsBlock).joinToString("") { it.groupValues[1] }
        val bytes = java.util.Base64.getDecoder().decode(base64)
        val source = javax.imageio.ImageIO.read(bytes.inputStream())
            ?: error("Could not decode the JDH logo PNG from LogoData.kt")
        val densities = mapOf("mdpi" to 48, "hdpi" to 72, "xhdpi" to 96, "xxhdpi" to 144, "xxxhdpi" to 192)
        val outRoot = launcherIconDir.get().asFile
        for ((density, size) in densities) {
            val scaled = java.awt.image.BufferedImage(size, size, java.awt.image.BufferedImage.TYPE_INT_RGB)
            val g = scaled.createGraphics()
            g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BICUBIC)
            g.setRenderingHint(java.awt.RenderingHints.KEY_RENDERING, java.awt.RenderingHints.VALUE_RENDER_QUALITY)
            g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON)
            g.drawImage(source, 0, 0, size, size, null)
            g.dispose()
            val dir = java.io.File(outRoot, "mipmap-$density").apply { mkdirs() }
            javax.imageio.ImageIO.write(scaled, "png", java.io.File(dir, "ic_launcher.png"))
            javax.imageio.ImageIO.write(scaled, "png", java.io.File(dir, "ic_launcher_round.png"))
        }
    }
}

// Generate the icon before any resource merging, so the PNGs are present when
// AGP merges resources. configureEach also matches the merge tasks AGP adds
// later in configuration, which a plain tasks.named("preBuild") cannot rely on.
tasks.configureEach {
    if (name.startsWith("merge") && name.contains("Resources")) {
        dependsOn("generateLauncherIcon")
    }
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
    sourceSets {
        getByName("main") {
            res.srcDir(launcherIconDir)
        }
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
