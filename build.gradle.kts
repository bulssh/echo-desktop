import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension

plugins {
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.compose) apply false
}

allprojects {
    group = "dev.echodesktop"
    version = providers.gradleProperty("app.version").get()
}

subprojects {
    // YouTube is read with the light Protocol Buffers, the extensions with the full ones, which hold the same
    // classes and more: only the full ones are kept, in the version the light ones come in.
    configurations.configureEach { exclude(group = "com.google.protobuf", module = "protobuf-javalite") }
    pluginManager.withPlugin("org.jetbrains.kotlin.jvm") {
        extensions.configure<KotlinJvmProjectExtension> {
            jvmToolchain(21)
            compilerOptions {
                jvmTarget.set(JvmTarget.JVM_21)
                allWarningsAsErrors.set(true)
                freeCompilerArgs.addAll("-Xjsr305=strict")
            }
        }
        tasks.withType<Test>().configureEach {
            useJUnitPlatform()
            // The Java shipped in the installer when it is there (see app/build.gradle.kts), as in CI.
            providers.environmentVariable("JAVA_HOME_25_X64").orNull?.takeIf { it.isNotBlank() }?.let {
                javaLauncher.set(project.extensions.getByType<JavaToolchainService>().launcherFor { languageVersion.set(JavaLanguageVersion.of(25)) })
            }
            maxHeapSize = "1g"
            testLogging {
                events("failed")
                exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
            }
        }
    }
}

// Resolved runtime dependencies of every module, for the vulnerability audit in CI
// (.github/scripts/osv_audit.py). Run: ./gradlew dependencyList
tasks.register("dependencyList") {
    group = "verification"
    description = "Writes build/dependencies.txt (group:artifact:version of all runtime dependencies)."
    val output = layout.buildDirectory.file("dependencies.txt")
    outputs.file(output)
    notCompatibleWithConfigurationCache("reads configurations of all projects")
    doLast {
        val coords = sortedSetOf<String>()
        subprojects.forEach { p ->
            // "onnx": repacked without its libraries for other systems, see voice/build.gradle.kts.
            listOf("runtimeClasspath", "onnx").mapNotNull(p.configurations::findByName).forEach { configuration ->
                configuration.incoming.resolutionResult.allComponents.forEach { c ->
                    val id = c.moduleVersion ?: return@forEach
                    if (id.group.isNotEmpty() && id.group != "dev.echodesktop") coords += "${id.group}:${id.name}:${id.version}"
                }
            }
        }
        output.get().asFile.writeText(coords.joinToString("\n", postfix = "\n"))
        println("${coords.size} dependencies written to ${output.get().asFile.name}")
    }
}

// Static analysis (detekt CLI from Maven Central): correctness rule sets, see config/detekt.yml.
val detektCli: Configuration by configurations.creating
dependencies { detektCli("io.gitlab.arturbosch.detekt:detekt-cli:1.23.8") }
tasks.register<JavaExec>("detekt") {
    group = "verification"
    description = "Runs detekt on all Kotlin sources."
    mainClass.set("io.gitlab.arturbosch.detekt.cli.Main")
    classpath = detektCli
    val sources = subprojects.map { it.file("src/main/kotlin") }.filter { it.isDirectory }
    inputs.files(sources)
    args(
        "--input", sources.joinToString(","),
        "--config", file("config/detekt.yml").path,
        "--build-upon-default-config",
        "--jvm-target", "21",
    )
}
