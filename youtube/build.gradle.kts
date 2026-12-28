// Built-in YouTube source. YouTube itself is read by NewPipeExtractor (GPL-3.0-or-later).
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
    `java-library`
}

dependencies {
    api(project(":core"))
    api(libs.echo.common)
    implementation(libs.newpipe.extractor)
    // In place of the light one (see the root build file).
    implementation(libs.protobuf.java)
    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.slf4j.api)

    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testImplementation(kotlin("test"))
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
    testRuntimeOnly(libs.junit.launcher)
    testRuntimeOnly(libs.logback.classic)
}

kotlin {
    // The extractor is built with a newer Kotlin than this project.
    compilerOptions { freeCompilerArgs.add("-Xskip-metadata-version-check") }
}

// Asks YouTube for real (search, album, stream): only with -Pecho.liveYoutube, never in a normal build.
tasks.test {
    if (providers.gradleProperty("echo.liveYoutube").isPresent) {
        systemProperty("echo.liveYoutube", "true")
        outputs.upToDateWhen { false }
        testLogging.showStandardStreams = true
    }
}
