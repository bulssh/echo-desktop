plugins {
    alias(libs.plugins.kotlin.jvm)
    `java-library`
}

dependencies {
    api(project(":core"))
    api(libs.echo.common)
    api(libs.kotlinx.coroutines.core)
    api(libs.okhttp)
    api(libs.org.json)
    implementation(libs.dex2jar.translator)
    implementation(libs.slf4j.api)

    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.junit.params)
    testImplementation(kotlin("test"))
    testImplementation(libs.kotlinx.coroutines.test)
    testRuntimeOnly(libs.junit.launcher)
    testRuntimeOnly(libs.logback.classic)
}

java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(21))
}

tasks.withType<JavaCompile>().configureEach {
    options.compilerArgs.addAll(listOf("-Xlint:all", "-Werror"))
}

// ---------------------------------------------------------------------------
// Test fixture: a tiny extension compiled to Java 8 bytecode, then to Dalvik
// bytecode (classes.dex) so the real dex -> JVM pipeline is exercised in tests.
// ---------------------------------------------------------------------------
val fixture: SourceSet by sourceSets.creating {
    compileClasspath += sourceSets.main.get().output
}

val dexTools: Configuration by configurations.creating

dependencies {
    "fixtureCompileOnly"(libs.echo.common)
    "fixtureCompileOnly"(libs.kotlinx.coroutines.core)
    dexTools("de.femtopedia.dex2jar:dex-tools:${libs.versions.dex2jar.get()}")
}

tasks.named<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>("compileFixtureKotlin") {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_1_8)
        allWarningsAsErrors.set(false)
        freeCompilerArgs.addAll("-Xlambdas=class", "-Xstring-concat=inline", "-Xsam-conversions=class")
    }
}
tasks.named<JavaCompile>("compileFixtureJava") {
    options.release.set(8)
    options.compilerArgs.removeAll(listOf("-Werror"))
}

val fixtureJar by tasks.registering(Jar::class) {
    from(fixture.output)
    archiveFileName.set("fixture.jar")
    destinationDirectory.set(layout.buildDirectory.dir("fixture"))
}

val fixtureDex by tasks.registering(JavaExec::class) {
    dependsOn(fixtureJar)
    val input = fixtureJar.flatMap { it.archiveFile }
    val output = layout.buildDirectory.file("fixture/classes.dex")
    inputs.file(input)
    outputs.file(output)
    classpath = dexTools
    mainClass.set("com.android.dx.command.Main")
    argumentProviders.add(CommandLineArgumentProvider {
        listOf("--dex", "--min-sdk-version=26", "--output=" + output.get().asFile.absolutePath, input.get().asFile.absolutePath)
    })
}

tasks.test {
    dependsOn(fixtureDex)
    // Same JVM options as the packaged application (see ADR-001 §4: Dalvik-verified code
    // translated by dex2jar is not always accepted by the stricter JVM verifier).
    jvmArgs("-XX:+UnlockDiagnosticVMOptions", "-XX:-BytecodeVerificationRemote")
    systemProperty("fixture.dex", layout.buildDirectory.file("fixture/classes.dex").get().asFile.absolutePath)
    // Compatibility reports are printed in the CI log.
    if (System.getenv("ECHO_REAL_EXTENSIONS_DIR") != null) testLogging.showStandardStreams = true
}
