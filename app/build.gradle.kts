import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

// The phone page is built by Vite in web/ and shipped inside the APK as assets/web/.
val webDir = rootProject.file("web")
val webAssets = layout.buildDirectory.dir("generated/webAssets")

val buildWeb by tasks.registering(Exec::class) {
    description = "Builds the phone page with Vite."
    workingDir = webDir
    // Through cmd on Windows, where pnpm may be installed as pnpm.exe or as pnpm.cmd.
    if (System.getProperty("os.name").lowercase().contains("win")) commandLine("cmd", "/c", "pnpm", "build")
    else commandLine("pnpm", "build")
    inputs.dir(webDir.resolve("src"))
    inputs.files(webDir.resolve("index.html"), webDir.resolve("package.json"), webDir.resolve("vite.config.ts"))
    outputs.dir(webDir.resolve("dist"))
}

val copyWeb by tasks.registering(Copy::class) {
    dependsOn(buildWeb)
    from(webDir.resolve("dist"))
    into(webAssets.map { it.dir("web") })
}

android {
    namespace = "homektv.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "homektv.app"
        minSdk = 26
        // The TV runs Android 14. Staying on its API level avoids behaviour changes it never sees.
        targetSdk = 34
        versionCode = 1
        versionName = "0.1.0"
        // armeabi-v7a is the TV; x86 is the Android TV emulator image used on the PC.
        ndk { abiFilters += listOf("armeabi-v7a", "x86") }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // Sideloaded onto one TV, never published: the debug key is enough.
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }

    buildFeatures { compose = true }

    sourceSets["main"].assets.srcDir(webAssets)

    packaging {
        // yt-dlp's Python runtime is shipped as native libraries that must be extracted to disk.
        jniLibs { useLegacyPackaging = true }
        resources {
            excludes += setOf("META-INF/INDEX.LIST", "META-INF/DEPENDENCIES", "META-INF/io.netty.versions.properties", "META-INF/AL2.0", "META-INF/LGPL2.1", "META-INF/versions/9/OSGI-INF/MANIFEST.MF")
        }
    }
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

tasks.named("preBuild") { dependsOn(copyWeb) }

dependencies {
    implementation(project(":core"))
    coreLibraryDesugaring(libs.desugar.nio)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.core.ktx)
    implementation(libs.coroutines.android)

    implementation(libs.media3.exoplayer)
    implementation(libs.media3.ui)
    implementation(libs.zxing.core)
    implementation(libs.youtubedl)
}
