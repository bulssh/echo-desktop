// The Android application is a build of its own: the desktop one never needs the Android tools.
// ./gradlew -p android :app:assembleRelease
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
        maven("https://jitpack.io") { content { includeGroup("com.github.acsbendi") } }
    }
    versionCatalogs { create("libs") { from(files("../gradle/libs.versions.toml")) } }
}

rootProject.name = "echo-android"
include(":app")

// Shared with the desktop, as they are.
for (module in listOf("core", "data", "playback", "voice")) {
    include(":$module")
    project(":$module").projectDir = file("../$module")
}
