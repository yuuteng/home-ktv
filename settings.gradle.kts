pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        maven("https://jitpack.io") {
            content { includeGroupByRegex("com\\.github\\..*") }
        }
    }
}

rootProject.name = "home-ktv"

include(":core", ":devserver")

// The TV app needs the Android SDK. Leave it out when no SDK is configured so that the
// PC-only modules (core, devserver) still build and test on their own.
val hasAndroidSdk = file("local.properties").exists() || System.getenv("ANDROID_HOME") != null
if (hasAndroidSdk && file("app/build.gradle.kts").exists()) include(":app")
