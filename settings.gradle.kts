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

include(":core", ":playback", ":data", ":youtube", ":platform-windows", ":app")

// Local debug recorder: packaged by development builds only (see app/build.gradle.kts).
include(":telemetry")
