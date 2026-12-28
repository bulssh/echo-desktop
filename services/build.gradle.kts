// Services built into the application, each one a source like those of the extensions.
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
    `java-library`
}

dependencies {
    api(project(":core"))
    api(libs.echo.common)
    api(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.slf4j.api)
    implementation(libs.jsoup)

    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testImplementation(kotlin("test"))
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
    testRuntimeOnly(libs.junit.launcher)
    testRuntimeOnly(libs.logback.classic)
}

// Asks the real services (LiveServicesTest): only with -Pecho.liveServices, never in a normal build.
tasks.test {
    if (providers.gradleProperty("echo.liveServices").isPresent) {
        systemProperty("echo.liveServices", "true")
        outputs.upToDateWhen { false }
        testLogging.showStandardStreams = true
    }
}
