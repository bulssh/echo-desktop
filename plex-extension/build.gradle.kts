// Echo extension for Plex Media Server music libraries.
//
// Built the same way as any Echo extension (Kotlin/JVM against the Echo `common` API), then
// converted to Dalvik bytecode and packed as `plex.eapk`. The application never bundles it:
// the user installs the .eapk from the Extensions screen, like any third-party extension.

plugins {
    alias(libs.plugins.kotlin.jvm)
}

val extVersion = "1.0.0"
val extVersionCode = 1

dependencies {
    // Provided at runtime by the host application (shared extension API).
    compileOnly(libs.echo.common)
    compileOnly(libs.kotlinx.coroutines.core)
    compileOnly(libs.org.json)

    testImplementation(libs.echo.common)
    testImplementation(libs.kotlinx.coroutines.core)
    testImplementation(libs.org.json)
    testImplementation(project(":extensions"))
    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(kotlin("test"))
    testImplementation(libs.kotlinx.coroutines.test)
    testRuntimeOnly(libs.junit.launcher)
    testRuntimeOnly(libs.logback.classic)
}

java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(21))
}

// Extension code targets Java 8 bytecode without invokedynamic, like the Echo extension
// template, so that it converts to Dalvik bytecode (and back to JVM in the app) unchanged.
tasks.named<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>("compileKotlin") {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_1_8)
        freeCompilerArgs.addAll("-Xlambdas=class", "-Xstring-concat=inline", "-Xsam-conversions=class")
    }
}
tasks.named<JavaCompile>("compileJava") {
    options.release.set(8)
}

val dexTools: Configuration by configurations.creating
val packer: Configuration by configurations.creating
dependencies {
    dexTools("de.femtopedia.dex2jar:dex-tools:${libs.versions.dex2jar.get()}")
    packer(project(":extensions"))
}

val dex by tasks.registering(JavaExec::class) {
    description = "Converts the extension classes to Dalvik bytecode."
    val input = tasks.jar.flatMap { it.archiveFile }
    val output = layout.buildDirectory.file("eapk/classes.dex")
    inputs.file(input)
    outputs.file(output)
    classpath = dexTools
    mainClass.set("com.android.dx.command.Main")
    argumentProviders.add(CommandLineArgumentProvider {
        listOf("--dex", "--min-sdk-version=26", "--output=" + output.get().asFile.absolutePath, input.get().asFile.absolutePath)
    })
}

val eapk by tasks.registering(JavaExec::class) {
    group = "build"
    description = "Builds build/eapk/plex.eapk, to install from the Extensions screen."
    dependsOn(dex)
    val input = layout.buildDirectory.file("eapk/classes.dex")
    val output = layout.buildDirectory.file("eapk/plex.eapk")
    inputs.file(input)
    inputs.property("version", extVersion)
    outputs.file(output)
    classpath = packer
    mainClass.set("dev.echodesktop.extensions.eapk.EapkPacker")
    argumentProviders.add(CommandLineArgumentProvider {
        listOf(
            input.get().asFile.absolutePath,
            output.get().asFile.absolutePath,
            "type=music",
            "class=dev.echodesktop.plex.PlexExtension",
            "id=plex",
            "name=Plex",
            "version=$extVersion",
            "version_code=$extVersionCode",
            "description=Music libraries of your Plex Media Server",
            "author=Echo Desktop",
        )
    })
}

tasks.assemble { dependsOn(eapk) }

tasks.test {
    dependsOn(eapk)
    // Same JVM options as the packaged application (see ADR-001 §4).
    jvmArgs("-XX:+UnlockDiagnosticVMOptions", "-XX:-BytecodeVerificationRemote")
    systemProperty("plex.eapk", layout.buildDirectory.file("eapk/plex.eapk").get().asFile.absolutePath)
}
