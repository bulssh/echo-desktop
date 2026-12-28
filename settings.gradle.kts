pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
        google()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        mavenCentral()
        google()
        // NewPipeExtractor is only published here.
        maven("https://jitpack.io") { content { includeGroupByRegex("com\\.github\\.TeamNewPipe.*") } }
    }
}

rootProject.name = "echo-desktop"

include(":core", ":extensions", ":playback", ":voice", ":data", ":platform-windows", ":services", ":youtube", ":app")

// Local debug recorder: packaged by development builds only (see app/build.gradle.kts).
include(":telemetry")

// Optional extension for Plex servers: built as a separate .eapk, never packaged in the installer.
include(":plex-extension")
